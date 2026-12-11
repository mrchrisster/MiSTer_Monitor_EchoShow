# SPDX-License-Identifier: AGPL-3.0-or-later
"""Picks the Monitor <-> SAM bridge.

samd (SAM's `test` branch) is preferred when its binary is installed; otherwise
SAM's older command-file bridge, then the status-only legacy fallback. HTTP
routes, sequence validation and network policy remain owned by Monitor.
"""
import importlib.util
import os
from pathlib import Path
import sys

_here = Path(__file__).resolve().parent
_samd = Path('/media/fat/Scripts/.MiSTer_SAM/samd')
_shared = Path('/media/fat/Scripts/.MiSTer_SAM/control/sam_control.py')
os.environ.setdefault('SAM_CONTROL_NETWORKS', str(_here / 'sam_control_networks.json'))
if _samd.is_file() and (_here / 'sam_control_samd.py').is_file():
    _path = _here / 'sam_control_samd.py'
elif _shared.is_file():
    _path = _shared
else:
    _path = _here / 'sam_control_legacy.py'
_spec = importlib.util.spec_from_file_location('sam_shared_control', _path)
_module = importlib.util.module_from_spec(_spec)
sys.modules[_spec.name] = _module
_spec.loader.exec_module(_module)
for _name in dir(_module):
    if not _name.startswith('_'):
        globals()[_name] = getattr(_module, _name)
