"""Host test for sam_control_samd against a fake samd socket. Run: python3 server/test_sam_control_samd.py"""
import json
import os
from pathlib import Path
import socket
import struct
import sys
import tempfile
import threading
import uuid

work = Path(tempfile.mkdtemp(prefix='samd'))
os.environ['SAMD_SOCKET'] = str(work / 's.sock')
os.environ['SAM_CONTROL_STORE'] = str(work / 'store')
networks = work / 'networks.json'
networks.write_text('{"trusted_networks":["127.0.0.0/8","192.168.0.0/24"]}')
os.environ['SAM_CONTROL_NETWORKS'] = str(networks)
os.environ['SAM_VIDEO_DIR'] = str(work / 'video')
sys.path.insert(0, str(Path(__file__).resolve().parent))
import sam_control_samd as bridge  # noqa: E402

PATH = '/media/fat/games/SNES/Super Mario World (USA).sfc'
state = {'active': True, 'core': 'snes', 'game': 'Super Mario World (USA)', 'path': PATH,
         'started': 1000, 'remaining': 87, 'paused': False}
received = []


def serve(server):
    while True:
        try:
            conn, _ = server.accept()
        except OSError:
            return  # the test closed the socket to simulate samd going down
        with conn:
            request = json.loads(conn.makefile().readline())
            received.append(request['cmd'])
            cmd = request['cmd']
            if cmd == 'status':
                reply = {'ok': True, 'data': state}
            elif cmd in ('next', 'prev', 'play', 'ignore', 'favorite'):
                reply = {'ok': True} if state['active'] else {'ok': False, 'error': 'SAM is not running'}
            elif cmd in ('mute', 'unmute'):
                state['muted'] = cmd == 'mute'
                reply = {'ok': True, 'data': {'muted': state['muted']}}
            elif cmd == 'volume':
                cur = state.get('volume', 7)
                arg = request.get('core')
                if arg == 'up':
                    state['volume'] = min(7, cur + 1)
                    reply = {'ok': True, 'data': {'volume': state['volume']}}
                elif arg == 'down':
                    state['volume'] = max(0, cur - 1)
                    reply = {'ok': True, 'data': {'volume': state['volume']}}
                else:
                    reply = {'ok': False, 'error': 'bad volume'}
            elif cmd == 'pause':
                state['paused'] = not state['paused']
                reply = {'ok': True}
            else:
                reply = {'ok': False, 'error': 'unknown command'}
            conn.sendall((json.dumps(reply) + '\n').encode())


server = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
server.bind(os.environ['SAMD_SOCKET'])
server.listen(8)
threading.Thread(target=serve, args=(server,), daemon=True).start()

checks = 0


def check(condition, label):
    global checks
    if not condition:
        raise SystemExit('FAIL: ' + label)
    checks += 1


def request(action, path=PATH, request_id=None):
    return bridge.validate({'action': action, 'expected_seq': 5, 'game_path': path,
                            'request_id': request_id or str(uuid.uuid4())})


ad = bridge.advertised()
check(ad['controls'] == ['next', 'prev', 'play', 'ignore', 'favorite', 'pause', 'mute'] and ad['paused'] is False, 'advertises running controls')
check(ad['target'] == PATH, 'advertises the game file as the command target')
check(bridge.owner()['rom_path'] == PATH and bridge.owner()['core'] == 'snes', 'owner from samd')

for action in ('next', 'prev', 'play', 'ignore', 'favorite'):
    received.clear()
    check(bridge.submit(request(action)) == (200, {'ok': True}), action + ' accepted')
    check(received == ['status', action], action + ' sends one samd command')

check(bridge.submit(request('next', path='/media/fat/games/SNES/Other.sfc'))[0] == 409, 'stale path is 409')

rid = str(uuid.uuid4())
received.clear()
check(bridge.submit(request('next', request_id=rid))[0] == 200, 'first id accepted')
check(bridge.submit(request('next', request_id=rid))[0] == 200, 'repeated id answered from journal')
check(received.count('next') == 1, 'repeated id skips only one game')
check(bridge.submit(request('prev', request_id=rid))[0] == 409, 'reused id for another action is 409')

check(bridge.submit(request('pause'))[0] == 200 and state['paused'], 'pause toggles on')
ad = bridge.advertised()
check('resume' in ad['controls'] and ad['paused'] and ad['remaining_seconds'] == 87, 'paused advertises resume')
received.clear()
check(bridge.submit(request('pause')) == (200, {'ok': True}) and state['paused'], 'pause while paused stays paused')
check('pause' not in received, 'no toggle sent when already paused')
check(bridge.submit(request('resume'))[0] == 200 and not state['paused'], 'resume toggles off')

# Mute: advertised as the opposite of samd's current state, and both commands pass through.
state['muted'] = False
ad = bridge.advertised()
check('mute' in ad['controls'] and 'unmute' not in ad['controls'] and ad['muted'] is False, 'mute offered while the games are audible')
state['muted'] = True
ad = bridge.advertised()
check('unmute' in ad['controls'] and 'mute' not in ad['controls'] and ad['muted'] is True, 'unmute offered while muted')
check(bridge.submit(request('unmute'))[0] == 200 and received[-1] == 'unmute' and state['muted'] is False, 'unmute is sent to samd')
state.pop('muted')

# Volume: advertised with current level 0..7, and down/up send samd volume commands.
state['volume'] = 5
ad = bridge.advertised()
check('volume_down' in ad['controls'] and 'volume_up' in ad['controls'] and ad['volume'] == 5, 'volume controls advertised with level')
check(bridge.submit(request('volume_down')) == (200, {'ok': True, 'volume': 4}) and state['volume'] == 4, 'volume_down lowers volume')
check(bridge.submit(request('volume_up')) == (200, {'ok': True, 'volume': 5}) and state['volume'] == 5, 'volume_up raises volume')
state.pop('volume')

# TV commercials: samd plays a video between games; SAM_state keeps the old game.
video = work / 'video'
video.mkdir()
avi = video / 'PSX-Croc 2 Back In Action.avi'
avi.write_bytes(b'RIFF\0\0\0\0AVI LIST\0\0\0\0hdrlavih' + struct.pack('<IIIIII', 56, 33367, 0, 0, 0, 933) + bytes(64))
saved = dict(state)
state.update(path=str(avi), game='Croc 2 Back In Action', system='PSX commercial', started=2000, remaining=-25)
ad = bridge.advertised()
check(ad['mode'] == 'video' and ad['commercial'] == {'title': 'Croc 2 Back In Action', 'system': 'PSX', 'path': str(avi)},
      'commercial reported with title, system and path')
check(ad['gametimer'] == 32 and ad['next_game_at'] == 2032, 'commercial counts down the AVI length')
check(bridge.submit(request('next', path=str(avi)))[0] == 200, 'skip during a commercial targets the video path')

# Newer samd: playing "commercial", the video outside SAM_VIDEO_DIR, plain system, its own length.
new = work / 'SAMvideos' / 'GB-Brain playing in Game Boy.mp4'
new.parent.mkdir()
state.update(path=str(new), game='Brain playing in Game Boy', system='Nintendo Game Boy', started=6000, playing='commercial', length=110)
ad = bridge.advertised()
check(ad['mode'] == 'video' and ad['commercial'] == {'title': 'Brain playing in Game Boy', 'system': 'Nintendo Game Boy', 'path': str(new)},
      'new samd commercial reported with title, system and path')
check(ad['gametimer'] == 110 and ad['next_game_at'] == 6110, 'new samd commercial uses samd length when the file is unreadable')
state.pop('playing'); state.pop('length')
mp4 = video / 'Bushido Blade.mp4'
mvhd = struct.pack('>I4sB3xIIII', 32, b'mvhd', 0, 0, 0, 1000, 30500) + bytes(4)
mp4.write_bytes(struct.pack('>I4s', 16, b'ftyp') + bytes(8) + struct.pack('>I4s', 8 + len(mvhd), b'moov') + mvhd)
state.update(path=str(mp4), system='PSX commercial', started=4000)
check(bridge.advertised()['next_game_at'] == 4031, 'MP4 length from mvhd')

unknown = video / 'Odd.mkv'
unknown.write_bytes(b'x')
state.update(path=str(unknown), started=5000)
ad = bridge.advertised()
check(ad['mode'] == 'video' and ad['next_game_at'] is None, 'unknown length: commercial without a countdown')
state.clear(); state.update(saved)

# Games samd launches without a file (Amiga): the target is samd's start time.
saved = dict(state)
state.update(path='', core='amiga', game='Rockstar (OCS)[pl]', started=6000)
ad = bridge.advertised()
check(ad['target'] == 'samd:6000' and 'next' in ad['controls'], 'pathless game advertises samd:<started>')
check(bridge.submit(request('next', path='samd:6000'))[0] == 200, 'skip a pathless game by its target')
check(bridge.submit(request('next', path='samd:5999'))[0] == 409, 'an older start time is stale')
try:
    bridge.validate({'action': 'next', 'expected_seq': 1, 'game_path': 'samd:x', 'request_id': str(uuid.uuid4())})
    check(False, 'malformed samd target rejected')
except ValueError:
    checks += 1
state.clear(); state.update(saved)

state['active'] = False
check(bridge.advertised() == {'controls': [], 'paused': False}, 'inactive advertises nothing')
check(bridge.submit(request('next'))[0] == 409, 'inactive is 409')
check(bridge.owner() is None, 'inactive has no owner')
state['active'] = True

try:
    bridge.validate({'action': 'reboot', 'expected_seq': 1, 'game_path': PATH, 'request_id': str(uuid.uuid4())})
    check(False, 'unknown action rejected')
except NotImplementedError:
    checks += 1
for bad in ({'action': 'next'}, {'action': 'next', 'expected_seq': -1, 'game_path': PATH, 'request_id': str(uuid.uuid4())},
            {'action': 'next', 'expected_seq': 1, 'game_path': 'rm -rf /', 'request_id': str(uuid.uuid4())}):
    try:
        bridge.validate(bad)
        check(False, 'malformed request rejected')
    except ValueError:
        checks += 1

M82 = ['Legend of Zelda', 'Super Mario Bros.', 'Punch-Out', 'Metroid', 'Ice Hockey', 'Super Mario Bros. 2',
       'Marble Madness', 'Off Road', 'Tetris', 'DuckTales', 'Mega Man 2', 'Super Mario Bros. 3']
check(bridge.m82_slot(M82, 'Legend of Zelda, The (USA) (Rev 1)') == 0, 'M82 slot ignores the moved article and tags')
check(bridge.m82_slot(M82, "Mike Tyson's Punch-Out!! (Japan, USA) (Rev 1)") == 2, 'M82 slot inside a longer name')
check(bridge.m82_slot(M82, 'Super Mario Bros. 3 (USA)') == 11 and bridge.m82_slot(M82, 'Super Mario Bros. (World) (HVC-SM)') == 1,
      'M82 prefers the longest matching slot')
check(bridge.m82_slot(M82, "Ivan 'Ironman' Stewart's Super Off Road (USA)") == 7, 'M82 slot ignores spacing')
check(bridge.m82_slot(M82, 'Excitebike (USA)') == -1, 'M82 game outside the list')
check(bridge.m82({'game': 'Metroid (USA)'}, M82) == {'slots': M82, 'slot': 3, 'kiosk': False}, 'M82 playing slot')
check(bridge.m82({'game': 'M82 Game Selectable Working Product Display (Europe) (Demo) (Kiosk)',
                  'prev_game': 'Super Mario Bros. 3 (USA)'}, M82) == {'slots': M82, 'slot': 0, 'kiosk': True},
      'M82 kiosk menu points at the next slot, wrapping')
check(bridge.m82({'game': 'M82 Game Selectable Working Product Display (Europe)', 'prev_game': ''}, M82)['slot'] == -1,
      'M82 kiosk menu without a previous game')
check(bridge.m82({'game': 'Metroid (USA)'}, [])['slot'] == -1, 'M82 without a list')

check(bridge.trusted('192.168.0.38') and not bridge.trusted('10.0.0.5'), 'trusted networks')

server.close()
os.unlink(os.environ['SAMD_SOCKET'])
check(bridge.advertised() == {'controls': [], 'paused': False}, 'samd down advertises nothing')
check(bridge.submit(request('next'))[0] == 503, 'samd down is 503')

print('sam_control_samd: %d checks passed' % checks)
