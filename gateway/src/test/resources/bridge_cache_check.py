"""Runs the real bridge against a Jedi cache file cut short, as a killed writer leaves one.

Usage: bridge_cache_check.py <folder holding jedi and parso> <python_bridge.py> <empty work folder>
Exit 0 when a fresh bridge process still completes; otherwise it says what failed.
"""
import glob
import hashlib
import json
import os
import subprocess
import sys

site, bridge, work = sys.argv[1], os.path.abspath(sys.argv[2]), sys.argv[3]
cache = os.path.join(work, 'cache')
module = os.path.realpath(os.path.join(work, 'planted_module.py'))
with open(module, 'w') as f:
    f.write('def planted_function():\n    return 1\n')

CODE = 'import planted_module\nplanted_module.planted_'


def complete():
    """One completion in a new bridge process, so nothing is held in memory from an earlier one."""
    env = dict(os.environ, PYTHONPATH=os.pathsep.join([site, work]), PYTHON3_JEDI_CACHE=cache, HOME=work)
    request = json.dumps({'command': 'get_completions', 'code': CODE, 'line': 2, 'column': len(CODE.split('\n')[1])})
    out = subprocess.run([sys.executable, '-u', bridge], input=request + '\n', capture_output=True, text=True,
                         cwd=work, env=env, timeout=120)
    lines = out.stdout.strip().split('\n')
    if len(lines) < 2:
        sys.exit('the bridge gave no answer: ' + out.stdout + out.stderr)
    return json.loads(lines[-1]), out.stderr


def texts(answer):
    return [c['text'] for c in answer.get('result', {}).get('completions', [])]


def pickles():
    wanted = hashlib.sha256(module.encode('utf-8')).hexdigest()
    return glob.glob(os.path.join(cache, '*', '*-' + wanted + '.pkl'))


first, said = complete()
if 'planted_function' not in texts(first):
    sys.exit('no completions before anything was planted: ' + json.dumps(first))
if len(pickles()) != 1:
    sys.exit('the module is not cached in the folder the bridge was given: ' + repr(pickles()))
if 'Jedi cache cleared' in said:
    sys.exit('the cache was cleared with nothing wrong in it: ' + said)
# the lengths the gateway's Windows path bound counts on
version_folder, name = pickles()[0].split(os.sep)[-2:]
if len(name) != 133 or len(version_folder) > 14:
    sys.exit('parso names its cache files differently now: ' + version_folder + os.sep + name)

# empty (EOFError) and half written (UnpicklingError)
for label, keep in (('empty', 0), ('half written', None)):
    path = pickles()[0]
    size = os.path.getsize(path)
    os.truncate(path, size // 2 if keep is None else keep)
    again, said = complete()
    if 'planted_function' not in texts(again):
        sys.exit('no completions with the cache file ' + label + ': ' + json.dumps(again))
    if said.count('Jedi cache cleared') != 1:
        sys.exit('no single stderr line for the ' + label + ' cache file: ' + said)
    if len(pickles()) != 1 or os.path.getsize(pickles()[0]) != size:
        sys.exit('the ' + label + ' cache file was not written again')
print('ok')
