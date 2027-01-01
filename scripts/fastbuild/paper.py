"""Read the Paper subset of the release matrix for Gradle."""
import json
from pathlib import Path
import tomllib

matrix = tomllib.loads((Path(__file__).resolve().parents[2] / 'gradle/versions.toml').read_text(encoding='utf8'))
targets = {}
for row in matrix.values():
    if 'paper_minecraft' not in row:
        continue
    anchor = row['anchor']
    if f'mc-{anchor}/paper' not in row['glue']:
        raise ValueError(f'Missing Paper project for {anchor}')
    targets[anchor] = dict(row, minecraft=row['paper_minecraft'], jar_suffix=anchor)
print(json.dumps(targets))
