"""Validate the self-contained release jars produced by the fastbuild matrix."""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import subprocess
import tomllib
import zipfile

root = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--strict-output', action='store_true', help='Reject unexpected JARs in output/')
parser.add_argument('--minecraft', choices=['26.4'], help='Verify only this Minecraft version')
args = parser.parse_args()
version = next(line.split('=', 1)[1].strip() for line in (root / 'gradle.properties').read_text(encoding='utf-8').splitlines()
               if line.startswith('mod_version='))
release_tag = os.environ.get('MAPSYNCER_RELEASE_TAG')
if release_tag:
    if not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?', release_tag):
        raise SystemExit(f'Invalid release tag: {release_tag}. Expected vMAJOR.MINOR.PATCH with an optional prerelease suffix.')
    if release_tag != f'v{version}':
        raise SystemExit(f'Release tag {release_tag} does not match gradle.properties mod_version={version}.')
matrix = tomllib.loads((root / 'gradle/versions.toml').read_text(encoding='utf-8'))
targets = {}
for group in matrix.values():
    for adapter in group.get('glue', ()):
        version_dir, loader = adapter.split('/')
        suffix = group.get('jar_suffix', version_dir.removeprefix('mc-'))
        targets.setdefault(loader, []).append(suffix)
required = ['com/mapsyncer/server/SyncRadiusPolicy.class', 'com/mapsyncer/server/ServerSyncHandlerLogic.class',
            'com/mapsyncer/platform/Platform.class', 'com/mapsyncer/mca/RegionConverterStandalone.class',
            'com/mapsyncer/net/jpountz/lz4/LZ4Factory.class',
            'assets/mapsyncer/lang/en_us.json', 'assets/mapsyncer/lang/zh_cn.json']
results = []
for loader, versions in targets.items():
    for mc in versions:
        if args.minecraft and mc != args.minecraft:
            continue
        path = root / 'output' / f'mapsyncer-{version}-{loader}-{mc}.jar'
        with zipfile.ZipFile(path) as jar:
            names = jar.namelist()
            missing = set(required) - set(names)
            if missing:
                raise RuntimeError(f'{path.name}: missing bundled entries {sorted(missing)}')
            if any(name.startswith('net/jpountz/') for name in names):
                raise RuntimeError(f'{path.name}: unrelocated LZ4 would conflict with C2ME')
            metadata = 'fabric.mod.json' if loader == 'fabric' else 'META-INF/mods.toml' if loader == 'forge' else 'META-INF/neoforge.mods.toml'
            if metadata not in names:
                raise RuntimeError(f'{path.name}: missing {metadata}')
            for lang in ['en_us', 'zh_cn']:
                strings = json.loads(jar.read(f'assets/mapsyncer/lang/{lang}.json'))
                if 'mapsyncer.command.radius_status' not in strings:
                    raise RuntimeError(f'{path.name}: missing radius translation')
        if (loader, mc) == ('forge', '1.20'):
            javap = str(Path(os.environ['JAVA_HOME']) / 'bin/javap') if os.environ.get('JAVA_HOME') else 'javap'
            bytecode = subprocess.run(
                [javap, '-c', '-classpath', str(path), 'com.mapsyncer.server.CacheGenerateCommand'],
                check=True, capture_output=True, text=True,
            ).stdout
            command_owner = 'Method net/minecraft/commands/Commands.'
            if command_owner + 'm_82127_:' not in bytecode or command_owner + 'literal:' in bytecode:
                raise RuntimeError(f'{path.name}: CacheGenerateCommand was not reobfuscated to Forge 1.20.1 SRG')
        results.append(dict(jar=path.name, sha256=hashlib.sha256(path.read_bytes()).hexdigest(), bytes=path.stat().st_size))
if args.strict_output:
    expected = {result['jar'] for result in results}
    unexpected = {path.name for path in (root / 'output').glob('*.jar')} - expected
    if unexpected:
        raise RuntimeError(f'Unexpected JARs in output/: {sorted(unexpected)}')
output = root / 'cache/tmp/review-sync/release-jars.json'
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(results, indent=2) + '\n', encoding='utf-8')
print(f'PASS: {len(results)} self-contained release jars; manifest: {output}')
