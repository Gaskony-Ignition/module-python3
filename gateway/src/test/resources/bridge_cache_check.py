"""Runs the real bridge's Jedi cache handling: a writer killed while saving, a damaged cache file, one that cannot be
removed, an unrelated decoding error, another parso, and the folder shared when there is no slot folder.

Usage: bridge_cache_check.py <folder holding jedi and parso> <python_bridge.py> <empty work folder>
Exit 0 when all hold; otherwise it says what failed.
"""
import glob
import hashlib
import json
import os
import shutil
import subprocess
import sys
import time

site, bridge, work = sys.argv[1], os.path.abspath(sys.argv[2]), sys.argv[3]
cache = os.path.join(work, 'cache')
ENV = dict(os.environ, PYTHONPATH=os.pathsep.join([site, work]), PYTHON3_JEDI_CACHE=cache, HOME=work)


def module(name):
    path = os.path.realpath(os.path.join(work, name + '.py'))
    with open(path, 'w') as f:
        f.write('def %s_function():\n    return 1\n' % name)
    return path


planted, neighbour, unfinished = module('planted'), module('neighbour'), module('unfinished')


def request(name):
    code = 'import %s\n%s.%s_' % (name, name, name)
    return {'command': 'get_completions', 'code': code, 'line': 2, 'column': len(code.split('\n')[1])}


def complete(name='planted', env=ENV):
    """One completion in a new bridge process, so nothing is held in memory from an earlier one."""
    out = subprocess.run([sys.executable, '-u', bridge], input=json.dumps(request(name)) + '\n', capture_output=True,
                         text=True, cwd=work, env=env, timeout=120)
    lines = out.stdout.strip().split('\n')
    if len(lines) < 2:
        sys.exit('the bridge gave no answer: ' + out.stdout + out.stderr)
    answer = json.loads(lines[-1])
    if name + '_function' not in texts(answer):
        sys.exit('no completions for ' + name + ': ' + json.dumps(answer) + out.stderr)
    return out.stderr


def texts(answer):
    return [c['text'] for c in answer.get('result', {}).get('completions', [])]


def pickles(path):
    wanted = hashlib.sha256(path.encode('utf-8')).hexdigest()
    return glob.glob(os.path.join(cache, '*', '*-' + wanted + '.pkl'))


def identity(path):
    s = os.stat(path)
    return s.st_ino, s.st_mtime_ns, s.st_size


def with_bridge(script):
    """Runs a script in a process that has the bridge loaded as a module."""
    head = ('import importlib.util, json, os, pickle, sys\n'
            'spec = importlib.util.spec_from_file_location("bridge", %r)\n'
            'bridge = importlib.util.module_from_spec(spec)\n'
            'spec.loader.exec_module(bridge)\n' % bridge)
    return subprocess.run([sys.executable, '-c', head + script], capture_output=True, text=True, cwd=work, env=ENV,
                          timeout=120)


said = complete()
complete('neighbour')
if len(pickles(planted)) != 1 or len(pickles(neighbour)) != 1:
    sys.exit('the modules are not cached in the folder the bridge was given')
if 'Jedi cache' in said:
    sys.exit('the cache was touched with nothing wrong in it: ' + said)
# the lengths the gateway's Windows path bound counts on
version_folder, name = pickles(planted)[0].split(os.sep)[-2:]
if len(name) != 133 or len(version_folder) > 14:
    sys.exit('parso names its cache files differently now: ' + version_folder + os.sep + name)

# a writer killed while saving: parso alone, so the only write under way is the one that is killed
killed = with_bridge('''
import parso, parso.cache
from pathlib import Path
bridge.use_whole_cache_files()
def half(item, f, protocol):
    data = pickle.dumps(item, protocol)
    f.write(data[:len(data) // 2])
    f.flush()
    os._exit(9)
pickle.dump = half
parso.load_grammar().parse(path=%r, cache=True, cache_path=Path(%r))
''' % (unfinished, cache))
if killed.returncode != 9:
    sys.exit('the writer was not killed while writing: ' + killed.stderr)
if pickles(unfinished):
    sys.exit('a partial cache file was left by a killed writer')
left = glob.glob(os.path.join(cache, '*', '*.tmp'))
if len(left) != 1:
    sys.exit('expected the unfinished temporary file, found ' + repr(left))
if len(pickles(planted)) != 1 or len(pickles(neighbour)) != 1:
    sys.exit('earlier cache files did not survive the killed writer')
complete('unfinished')
if glob.glob(os.path.join(cache, '*', '*.tmp')) or len(pickles(unfinished)) != 1:
    sys.exit('the unfinished file was not removed at the next start')

# a damaged file, empty (EOFError) and half written (UnpicklingError): only it goes
marker = os.path.join(cache, 'marker')
open(marker, 'w').close()
kept = identity(pickles(neighbour)[0])
for label, keep in (('empty', 0), ('half written', None)):
    path = pickles(planted)[0]
    size = os.path.getsize(path)
    os.truncate(path, size // 2 if keep is None else keep)
    said = complete()
    if said.count('Jedi cache file removed') != 1:
        sys.exit('no single stderr line for the ' + label + ' cache file: ' + said)
    if not os.path.exists(marker) or identity(pickles(neighbour)[0]) != kept:
        sys.exit('more than the ' + label + ' cache file was removed: ' + said)
    if len(pickles(planted)) != 1 or os.path.getsize(pickles(planted)[0]) != size:
        sys.exit('the ' + label + ' cache file was not written again')

# a file with a string that is not UTF-8 (a zeroed tail can leave one) is damaged too
with open(pickles(planted)[0], 'wb') as f:
    f.write(b'\x80\x04\x8c\x01\xff\x94.')
said = complete()
if said.count('Jedi cache file removed') != 1 or 'UnicodeDecodeError' not in said:
    sys.exit('the file with a bad string was not removed by itself: ' + said)

# running out of memory while loading says nothing about the file: it is kept
kept_planted = identity(pickles(planted)[0])
short = with_bridge('''
import parso
from pathlib import Path
def none(f):
    raise MemoryError('no memory')
pickle.load = none
bridge.use_whole_cache_files()
parso.load_grammar().parse(path=%r, cache=True, cache_path=Path(%r))
''' % (planted, cache))
if 'MemoryError' not in short.stderr or not pickles(planted) or identity(pickles(planted)[0]) != kept_planted:
    sys.exit('a good cache file was dropped when memory ran out: ' + short.stderr)

# a decoding error that does not come from loading a cache file: nothing is cleared, and nothing is tried twice
unrelated = with_bridge('''
calls = []
def bad(self, *args):
    calls.append(1)
    raise UnicodeDecodeError('utf-8', b'\\xff', 0, 1, 'not from the cache')
bridge.PythonBridge._complete = bad
answer = bridge.PythonBridge().get_completions(%r, 2, %d)
print(json.dumps([len(calls), answer['success']]))
''' % (request('planted')['code'], request('planted')['column']))
if unrelated.returncode != 0 or unrelated.stdout.strip().split('\n')[-1] != '[1, false]' or not os.path.exists(marker):
    sys.exit('an unrelated decoding error was treated as cache damage: ' + unrelated.stdout + unrelated.stderr)


def changed_parso(label, changes):
    """A copy of parso with its cache module edited, and the environment that uses it."""
    other = os.path.join(work, label)
    shutil.copytree(os.path.join(site, 'parso'), os.path.join(other, 'parso'), ignore=shutil.ignore_patterns('__pycache__'))
    source = os.path.join(other, 'parso', 'cache.py')
    with open(source, encoding='utf-8') as f:
        text = f.read()
    for old, new in changes:
        if old not in text:
            sys.exit('parso no longer has the text to change: ' + old)
        text = text.replace(old, new)
    with open(source, 'w', encoding='utf-8') as f:
        f.write(text)
    return dict(ENV, PYTHONPATH=os.pathsep.join([other, site, work]))


# a parso that calls its private functions differently: its own save, and completions still come back
for label, changes in (
        ('sigpath', (('def _get_hashed_path(hashed_grammar, path, cache_path=None):\n'
                      '    directory = _get_cache_directory_path(cache_path=cache_path)',
                      'def _get_hashed_path(hashed_grammar, path, folder=None):\n'
                      '    directory = _get_cache_directory_path(cache_path=folder)'),
                     ('_get_hashed_path(hashed_grammar, path, cache_path=cache_path)',
                      '_get_hashed_path(hashed_grammar, path, folder=cache_path)'))),
        ('sigsave', (('def _save_to_file_system(hashed_grammar, path, item, cache_path=None):',
                      'def _save_to_file_system(hashed_grammar, path, item, kind, cache_path=None):'),
                     ('_save_to_file_system(hashed_grammar, path, item, cache_path=cache_path)\n        except',
                      "_save_to_file_system(hashed_grammar, path, item, 'x', cache_path=cache_path)\n        except")))):
    changed = changed_parso(label, changes)
    fresh_module = module(label)
    said = complete(label, env=changed)
    if 'this parso saves differently' not in said or len(pickles(fresh_module)) != 1:
        sys.exit('the parso with a changed signature (' + label + ') was not saved by its own save: ' + said)
    if label == 'sigpath':
        # and a damaged file it cannot be asked for: the whole cache goes
        os.truncate(pickles(fresh_module)[0], 0)
        said = complete(label, env=changed)
        if 'Jedi cache cleared' not in said:
            sys.exit('a damaged file under a changed parso was not cleared: ' + said)
        open(marker, 'w').close()

# a parso that names a private function differently: its own cache handling, and completions still come back
for old_name in ('_get_hashed_path', '_load_from_file_system', '_save_to_file_system'):
    other = os.path.join(work, 'other' + old_name)
    shutil.copytree(os.path.join(site, 'parso'), os.path.join(other, 'parso'), ignore=shutil.ignore_patterns('__pycache__'))
    source = os.path.join(other, 'parso', 'cache.py')
    with open(source, encoding='utf-8') as f:
        text = f.read()
    with open(source, 'w', encoding='utf-8') as f:
        f.write(text.replace(old_name, old_name + '_renamed'))
    said = complete(env=dict(ENV, PYTHONPATH=os.pathsep.join([other, site, work])))
    if 'this parso has no ' + old_name not in said:
        sys.exit('the renamed parso was not the one used: ' + said)

# no slot folder: in Jedi's own folder, which other processes share, only an old unfinished file goes
shared_env = {name: value for name, value in ENV.items() if name != 'PYTHON3_JEDI_CACHE'}
shared_env['XDG_CACHE_HOME'] = os.path.join(work, 'xdg')
complete(env=shared_env)
version_folder = os.path.dirname(glob.glob(os.path.join(work, 'xdg', 'jedi', '*', '*.pkl'))[0])
old, fresh = os.path.join(version_folder, 'old.tmp'), os.path.join(version_folder, 'fresh.tmp')
for path in (old, fresh):
    open(path, 'w').close()
os.utime(old, (time.time() - 7200,) * 2)
complete(env=shared_env)
if os.path.exists(old) or not os.path.exists(fresh):
    sys.exit('in the shared folder: old left %s, fresh left %s' % (os.path.exists(old), os.path.exists(fresh)))

# a damaged file that cannot be removed: the whole cache goes, and the completion still comes back
os.truncate(pickles(planted)[0], 0)
stuck = with_bridge('''
real = os.remove
def refuse(path, *args, **kwargs):
    if str(path).endswith('.pkl'):
        raise PermissionError('held')
    real(path, *args, **kwargs)
os.remove = refuse
print(json.dumps(bridge.PythonBridge().get_completions(%r, 2, %d)))
''' % (request('planted')['code'], request('planted')['column']))
if stuck.returncode != 0 or 'planted_function' not in texts(json.loads(stuck.stdout.strip().split('\n')[-1])):
    sys.exit('no completions when the damaged file cannot be removed: ' + stuck.stdout + stuck.stderr)
if 'Jedi cache cleared' not in stuck.stderr or os.path.exists(marker):
    sys.exit('the whole cache was not cleared as the last resort: ' + stuck.stderr)
print('ok')
