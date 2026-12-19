# SPDX-License-Identifier: AGPL-3.0-or-later
"""Monitor <-> SAM bridge for SAM's samd daemon (mister_sam branch `test`).

samd listens on a Unix socket: one JSON request line, one JSON reply line per
connection. This module gives the Monitor server the same names as the older
command-file bridge (owner, trusted, MAX_REQUEST, validate, journal_lookup,
submit, advertised), so mister_status_server.py needs no changes.

No shell is involved: actions are allowlisted and mapped to fixed samd commands,
and game_path is only ever compared, never executed or sent as a command.
See SAM_CONTROL_API.txt (the contract) and SAM_CONTROL_FOR_MONITOR.md.
"""
import ipaddress
import json
import math
import os
import re
import struct
from pathlib import Path
import socket
import threading
import time
import uuid

from sam_status import read_sam_status

SOCKET = os.environ.get('SAMD_SOCKET', '/tmp/.SAM_tmp/samd.sock')
STORE = Path(os.environ.get('SAM_CONTROL_STORE', '/media/fat/Scripts/.config/mister_monitor/sam-control'))
NETWORKS = Path(os.environ.get('SAM_CONTROL_NETWORKS', str(Path(__file__).with_name('sam_control_networks.json'))))
MAX_REQUEST = 4096
JOURNAL_LIMIT = 65536      # bytes; older request ids are trimmed beyond this
JOURNAL_KEEP = 64          # records kept when trimming (the contract asks for ~32)
STATUS_TIMEOUT = 1.5       # status runs on every snapshot, so keep it short

# Monitor action -> samd command. pause/resume are mapped to samd's toggle
# only after reading its paused state (samd has no set-state commands yet).
M82_LIST = Path(os.environ.get('SAM_M82_LIST', '/media/fat/Scripts/.MiSTer_SAM/SAM_Gamelists/m82_list.txt'))
M82_KIOSK = 'm82 game selectable'
COMMANDS = {'next': 'next', 'prev': 'prev', 'play': 'play', 'ignore': 'ignore', 'favorite': 'favorite', 'mute': 'mute', 'unmute': 'unmute'}
VOLUME_ARGS = {'volume_down': 'down', 'volume_up': 'up'}
ACTIONS = ('next', 'prev', 'play', 'ignore', 'favorite', 'pause', 'resume', 'mute', 'unmute', 'volume_down', 'volume_up')


def samd(cmd, timeout=STATUS_TIMEOUT, **extra):
    """One request to samd. Returns its reply dict; raises OSError/ValueError if samd is down."""
    s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    s.settimeout(timeout)
    payload = {'cmd': cmd}
    payload.update(extra)
    try:
        s.connect(SOCKET)
        s.sendall((json.dumps(payload) + '\n').encode())
        buf = b''
        while not buf.endswith(b'\n'):
            chunk = s.recv(65536)
            if not chunk:
                break
            buf += chunk
            if len(buf) > 65536:
                raise ValueError('samd reply too large')
    finally:
        s.close()
    reply = json.loads(buf)
    if not isinstance(reply, dict):
        raise ValueError('Invalid samd reply')
    return reply


def status():
    """samd's live state, or None when samd is unreachable."""
    try:
        reply = samd('status')
    except (OSError, ValueError):
        return None
    data = reply.get('data') if reply.get('ok') else None
    return data if isinstance(data, dict) else None


def owner():
    """The current SAM selection, for the server's name-only log entries."""
    data = status()
    if not data or not data.get('active'):
        return None
    return {'core': data.get('core', ''), 'game': data.get('game', ''),
            'rom_path': data.get('path', ''), 'mode': 'normal'}


VIDEO_DIR = os.environ.get('SAM_VIDEO_DIR', '/media/fat/video') + '/'
_lengths = {}


def _avi_length(f):
    head = f.read(512)
    at = head.find(b'avih')
    if head[:4] != b'RIFF' or at < 0:
        return None
    micro, _, _, _, frames = struct.unpack('<IIIII', head[at + 8:at + 28])
    return frames * micro / 1e6 or None


def _mp4_length(f):
    end = os.fstat(f.fileno()).st_size
    position, limit = 0, end
    while position + 8 <= limit:
        f.seek(position)
        size, kind = struct.unpack('>I4s', f.read(8))
        header = 8
        if size == 1:
            size, header = struct.unpack('>Q', f.read(8))[0], 16
        elif size == 0:
            size = limit - position
        if size < header:
            return None
        if kind == b'moov':
            position, limit = position + header, position + size  # descend into moov
            continue
        if kind == b'mvhd':
            version = f.read(1)[0]
            f.seek(3, 1)
            if version == 1:
                f.seek(16, 1); scale, duration = struct.unpack('>IQ', f.read(12))
            else:
                f.seek(8, 1); scale, duration = struct.unpack('>II', f.read(8))
            return duration / scale if scale else None
        position += size
    return None


def video_length(path):
    """Seconds of a SAM commercial, read from the file's own header; None when unknown."""
    try:
        stamp = os.stat(path).st_mtime
        cached = _lengths.get(path)
        if cached and cached[0] == stamp:
            return cached[1]
        reader = {'.avi': _avi_length, '.mp4': _mp4_length}.get(os.path.splitext(path)[1].lower())
        with open(path, 'rb') as f:
            length = reader(f) if reader else None
    except (OSError, ValueError, struct.error, IndexError):
        return None
    if len(_lengths) > 256:
        _lengths.clear()
    _lengths[path] = (stamp, length)
    return length


def target(data):
    """What a command must name: samd's file, or for games samd launches without one
    (Amiga), its start time, which changes with every game."""
    path = str(data.get('path') or '')
    started = data.get('started')
    if path:
        return path
    if isinstance(started, int) and started > 0:
        return 'samd:%d' % started
    return ''


def commercial(data):
    """samd plays TV commercials between games without touching /tmp/SAM_state."""
    path = str(data.get('path', ''))
    # Newer samd (main-bc4e247 and later) says so itself: playing "commercial", the video under
    # /tmp/.SAM_tmp/SAMvideos and the advertised system as its plain name.
    return (data.get('playing') == 'commercial' or path.startswith(VIDEO_DIR)
            or str(data.get('system', '')).endswith(' commercial'))


def _m82_key(name):
    # "Legend of Zelda, The (USA) (Rev 1)" -> "legendofzeldathe": no tags, letters and digits only.
    return re.sub(r'[^a-z0-9]', '', re.sub(r'\s*[(\[].*$', '', name).lower())


def m82_slot(slots, game):
    """Index of the M82 slot a game belongs to: the longest slot name the game's name contains, -1 if none."""
    key, best, length = _m82_key(game), -1, 0
    for index, slot in enumerate(slots):
        wanted = _m82_key(slot)
        if wanted and wanted in key and len(wanted) > length:
            best, length = index, len(wanted)
    return best


def m82(data, slots=None):
    """The M82 lineup for the Echo: slot names, the playing (or, on the kiosk menu, the next) slot."""
    if slots is None:
        try:
            slots = [line.strip() for line in M82_LIST.read_text(encoding='utf-8', errors='replace').splitlines()
                     if line.strip() and not line.lstrip().startswith('#')][:12]
        except OSError:
            slots = []
    game = str(data.get('game', ''))
    kiosk = M82_KIOSK in game.lower()
    if kiosk:
        previous = m82_slot(slots, str(data.get('prev_game', '')))
        slot = (previous + 1) % len(slots) if slots and previous >= 0 else -1
    else:
        slot = m82_slot(slots, game)
    return {'slots': slots, 'slot': slot, 'kiosk': kiosk}


def advertised():
    data = status()
    if not data or not data.get('active') or not target(data):
        return {'controls': [], 'paused': False}
    paused = bool(data.get('paused', False))
    remaining = max(0, int(data.get('remaining', 0) or 0))
    muted = bool(data.get('muted', False))
    controls = ['next', 'prev', 'play', 'ignore', 'favorite', 'resume' if paused else 'pause', 'unmute' if muted else 'mute']
    result = {'controls': controls, 'paused': paused, 'muted': muted, 'target': target(data)}
    volume = data.get('volume')
    if type(volume) is int and 0 <= volume <= 7:
        controls.extend(('volume_down', 'volume_up'))
        result['volume'] = volume
    if data.get('mode') == 'm82':
        result['m82'] = m82(data)
    if commercial(data):
        # SAM_state still describes the previous game, and samd's remaining is not the
        # video's: count down the video's own length (H264 core: AVI or MP4) from when
        # samd started it.
        system = str(data.get('system', ''))
        result['mode'] = 'video'
        result['commercial'] = {'title': str(data.get('game', '')),
                                'system': system[:-len(' commercial')] if system.endswith(' commercial') else system,
                                'path': str(data['path'])}
        length, started = video_length(str(data['path'])), data.get('started')
        if not length and isinstance(data.get('length'), (int, float)) and data['length'] > 0:
            length = data['length']  # samd reports the video's length itself
        if length and isinstance(started, (int, float)) and started > 0:
            result['gametimer'] = int(math.ceil(length))
            result['next_game_at'] = int(started) + int(math.ceil(length))
        else:
            result['gametimer'], result['next_game_at'] = 0, None
        return result
    if paused:
        result['remaining_seconds'] = remaining
    else:
        # SAM_state's start_time + timer goes stale after a resume; samd's
        # remaining is authoritative. Only override when they disagree, so the
        # countdown doesn't jitter by a second between polls.
        deadline = int(time.time()) + remaining
        current = read_sam_status().get('next_game_at')
        if current is None or abs(current - deadline) > 2:
            result['next_game_at'] = deadline
    return result


def validate(request):
    if not isinstance(request, dict) or set(request) != {'action', 'expected_seq', 'game_path', 'request_id'}:
        raise ValueError('Expected action, expected_seq, game_path and request_id')
    if type(request['expected_seq']) is not int or request['expected_seq'] < 0:
        raise ValueError('Invalid expected_seq')
    path = request['game_path']
    if (not isinstance(path, str) or not (path.startswith('/') or re.fullmatch(r'samd:\d{1,20}', path))
            or len(path.encode('utf-8')) > 2048
            or '\n' in path or '\r' in path or '\0' in path):
        raise ValueError('Invalid game_path')
    if not isinstance(request['action'], str):
        raise ValueError('Invalid action')
    if request['action'] not in ACTIONS:
        raise NotImplementedError('Unsupported SAM action')
    if not isinstance(request['request_id'], str) or len(request['request_id']) != 36:
        raise ValueError('request_id must be a UUID')
    request = dict(request)
    request['request_id'] = str(uuid.UUID(request['request_id']))
    return request


def fingerprint(request):
    return {key: request[key] for key in ('action', 'expected_seq', 'game_path')}


def journal_lookup(request):
    entry = None
    try:
        with open(STORE / 'requests.jsonl', encoding='utf-8') as source:
            for line in source:
                try:
                    value = json.loads(line)
                except ValueError:
                    continue  # a crash can leave a partial line
                if value.get('id') == request['request_id']:
                    entry = value
    except FileNotFoundError:
        pass
    if entry is None:
        return None
    if entry.get('request') != fingerprint(request):
        return 409, {'ok': False, 'error': 'request_id was already used for another command'}
    return entry.get('code', 503), entry.get('body', {'ok': False, 'error': 'Command was already submitted; result unavailable'})


def journal(request, code=None, body=None):
    STORE.mkdir(parents=True, exist_ok=True)
    path = STORE / 'requests.jsonl'
    value = {'id': request['request_id'], 'request': fingerprint(request)}
    if code is not None:
        value.update(code=code, body=body)
    with open(path, 'a', encoding='utf-8') as target:
        target.write('\n' + json.dumps(value, separators=(',', ':')) + '\n')
        target.flush()
        os.fsync(target.fileno())
    _trim(path)


def _trim(path):
    try:
        if path.stat().st_size <= JOURNAL_LIMIT:
            return
        lines = [line for line in path.read_text(encoding='utf-8').splitlines() if line.strip()]
        tmp = path.with_name(path.name + '.tmp')
        tmp.write_text('\n'.join(lines[-JOURNAL_KEEP:]) + '\n', encoding='utf-8')
        os.replace(tmp, path)
    except OSError:
        pass


def trusted(address):
    try:
        with open(NETWORKS, encoding='utf-8') as source:
            networks = json.load(source)
        ip = ipaddress.ip_address(address)
        return any(ip in ipaddress.ip_network(net) for net in networks.get('trusted_networks', []))
    except (OSError, ValueError, AttributeError):
        return False


_lock = threading.Lock()


def submit(request):
    """Check the selection is still current, then send one samd command. Returns (code, body)."""
    with _lock:
        cached = journal_lookup(request)
        if cached is not None:
            return cached
        try:
            data = samd('status')
        except (OSError, ValueError):
            return 503, {'ok': False, 'error': 'SAM is not reachable'}
        data = data.get('data') if data.get('ok') else None
        if not isinstance(data, dict) or not data.get('active'):
            return 409, {'ok': False, 'error': 'SAM is not active'}
        if target(data) != request['game_path']:
            return 409, {'ok': False, 'error': 'SAM selection changed'}
        action = request['action']
        paused = bool(data.get('paused', False))
        extra = {}
        if action in ('pause', 'resume'):
            if (action == 'pause') == paused:
                code, body = 200, {'ok': True}  # already in the requested state
                journal(request, code, body)
                return code, body
            cmd = 'pause'  # samd's pause toggles
        elif action in VOLUME_ARGS:
            cmd, extra = 'volume', {'core': VOLUME_ARGS[action]}
        else:
            cmd = COMMANDS[action]
        journal(request)  # reserve the id before samd can act on it
        try:
            reply = samd(cmd, timeout=5, **extra)
            if reply.get('ok'):
                code, body = 200, {'ok': True}
                if isinstance(reply.get('data'), dict) and type(reply['data'].get('volume')) is int:
                    body['volume'] = reply['data']['volume']
            else:
                code, body = 409, {'ok': False, 'error': str(reply.get('error') or 'SAM refused the command')[:200]}
        except (OSError, ValueError):
            code, body = 503, {'ok': False, 'error': 'SAM did not answer'}
        journal(request, code, body)
        return code, body
