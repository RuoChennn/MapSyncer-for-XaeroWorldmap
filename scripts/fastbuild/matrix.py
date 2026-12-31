"""Version matrix shared by Gradle, fastbuild, CI and release verification."""
import json
import re
from pathlib import Path
import sys
import tomllib

ROOT = Path(__file__).resolve().parents[2]
ROWS = tomllib.loads((ROOT / 'gradle/versions.toml').read_text(encoding='utf8'))
TARGETS = {}
for group, row in ROWS.items():
    for project in row.get('glue', []):
        directory, loader = project.split('/')
        anchor = row['anchor']
        key = f'{loader}-{anchor}'
        if loader not in ('fabric', 'forge', 'neoforge') or not re.fullmatch(r'\d+(?:\.\d+)+', anchor):
            raise ValueError(f'Invalid target: {project}')
        if directory != f'mc-{anchor}' or key in TARGETS:
            raise ValueError(f'Invalid or duplicate target {project}')
        profile = row.get(f'{loader}_profile', loader)
        if not re.fullmatch(r'[a-z0-9-]+', profile):
            raise ValueError(f'Invalid toolchain profile: {profile}')
        shared = [ROWS['common']['path'], row['path']]
        if row.get('loader_group'):
            shared.append(f"libs/loader-{loader}-{row['loader_group']}")
        if row.get('loader_group') == '26':
            if row.get('integer_argument') not in ('brigadier', 'minecraft'):
                raise ValueError(f'{key}: choose integer_argument = brigadier or minecraft')
            if loader == 'neoforge' and row.get('neo_config_type') not in ('SERVER', 'SYNCED'):
                raise ValueError(f'{key}: choose neo_config_type = SERVER or SYNCED')
        TARGETS[key] = dict(row, project=project, loader=loader, profile=profile,
                            shared=shared, group=group, target=key)


def select(selector):
    if selector == 'all':
        return list(TARGETS)
    result = [key for key, row in TARGETS.items()
              if selector in (key, row['loader'], row['anchor'], row['profile'])]
    if not result:
        raise ValueError(f'Unknown target {selector}')
    return result


def affected(paths):
    result = set()
    for path in paths:
        if path.endswith('.md') or path.startswith('docs/'):
            continue
        matches = {key for key, row in TARGETS.items()
                   if any(path.startswith(base + '/') for base in [row['project'], *row['shared']])}
        if not matches:
            return list(TARGETS)
        result.update(matches)
    return sorted(result)


if __name__ == '__main__':
    if sys.argv[1:] == ['--affected']:
        print(','.join(affected(sys.stdin.read().splitlines())))
    else:
        print(json.dumps(TARGETS))
