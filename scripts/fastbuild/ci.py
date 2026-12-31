"""Emit only known matrix keys, even for pull requests and manual inputs."""
import os
import subprocess

from matrix import ROOT, affected, select

if os.getenv('GITHUB_EVENT_NAME') == 'pull_request':
    paths = subprocess.check_output(
        ['git', 'diff', '--name-only', '-z', '--no-renames', os.environ['PR_BASE'], 'HEAD'],
        cwd=ROOT).decode('utf-8', errors='replace').split('\0')
    targets = affected([path for path in paths if path])
else:
    targets = select(os.environ.get('BUILD_TARGET') or 'all')

with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as output:
    print('targets=' + ','.join(targets), file=output)
    print('forge=' + str(any(t.startswith('forge-') for t in targets)).lower(), file=output)
    print('regression=' + str('fabric-1.21.1' in targets).lower(), file=output)
