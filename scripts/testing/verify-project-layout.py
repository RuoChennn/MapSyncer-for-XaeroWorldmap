"""Check matrix structure, source composition and fastbuild dispatch without Gradle."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
FASTBUILD = ROOT / 'scripts/fastbuild'
sys.path.insert(0, str(FASTBUILD))
from matrix import TARGETS, affected


def version(value):
    parts = tuple(map(int, value.split('.')))
    return parts + (0,) * (3 - len(parts))


def check_ranges(row):
    """The supported grammar is a union of inclusive-lower, exclusive-upper intervals."""
    fabric = row['minecraft_range_fabric']
    fabric = [fabric] if isinstance(fabric, str) else fabric
    bounds = []
    for interval in fabric:
        match = re.fullmatch(r'>=([\d.]+) <([\d.]+)', interval)
        if not match:
            return f'Invalid Fabric interval {interval}'
        bounds.append(match.groups())
    if ','.join(f'[{lo},{hi})' for lo, hi in bounds) != row['minecraft_range_forge']:
        return 'Fabric and Forge ranges disagree'
    for value in row['includes'] + row['excludes']:
        if not re.fullmatch(r'\d+(?:\.\d+)+', value):
            continue
        matches = sum(version(lo) <= version(value) < version(hi) for lo, hi in bounds)
        if matches != int(value in row['includes']):
            return f'Unexpected metadata coverage for {value}'


def check_layout():
    errors = []
    projects = {row['project'] for row in TARGETS.values()}
    actual = {p.parent.relative_to(ROOT).as_posix() for p in ROOT.glob('mc-*/*/build.gradle')}
    if projects != actual:
        errors.append(f'Matrix/project mismatch: {sorted(projects ^ actual)}')
    if list(ROOT.glob('mc-*/shared')):
        errors.append('Move shared sources under libs/')
    jars = set()
    for target, row in TARGETS.items():
        project = ROOT / row['project']
        if not re.fullmatch(r'mc-\d+(?:\.\d+)+/(fabric|forge|neoforge)', row['project']):
            errors.append(f'Invalid loader project: {project}')
        if row['anchor'].startswith('26.') and row['loader'] == 'forge':
            errors.append(f'Unsupported Forge target: {target}')
        if row['minecraft'] not in row['includes'] or set(row['includes']) & set(row['excludes']):
            errors.append(f'Invalid version coverage: {target}')
        problem = check_ranges(row)
        if problem:
            errors.append(f'{target}: {problem}')
        jar = (row['loader'], row['jar_suffix'])
        if jar in jars:
            errors.append(f'Duplicate release JAR: {jar}')
        jars.add(jar)
        if not (project / 'build.gradle').is_file():
            continue
        gradle = (project / 'build.gradle').read_text(encoding='utf-8')
        if 'gradle/target.gradle' not in gradle or 'libs/mc-' in gradle and '/src/main/' in gradle:
            errors.append(f'{target}: use matrix source sets')
        classes = {}
        for base in [*row['shared'], row['project']]:
            src = ROOT / base / 'src/main/java'
            if not src.is_dir() and base != row['project']:
                errors.append(f'{target}: missing {src}')
            for file in src.rglob('*.java'):
                relative = file.relative_to(src)
                if relative in classes:
                    errors.append(f'{target}: duplicate {file} and {classes[relative]}')
                classes[relative] = file
        for name in ('ConversionOrchestrator', 'MapPacketHandler', 'MapSyncerCommandLogic', 'MapSyncer'):
            if not any(p.stem == name for p in classes):
                errors.append(f'{target}: missing {name}')
        for base in row['shared']:
            if target not in affected([base + '/src/main/java/Example.java']):
                errors.append(f'{target}: CI misses {base}')
        if affected([row['project'] + '/build.gradle']) != [target]:
            errors.append(f'{target}: CI target selection mismatch')
    for ext in ('bat', 'sh'):
        if 'build.py' not in (FASTBUILD / f'build-target.{ext}').read_text(encoding='utf-8'):
            errors.append(f'Missing {ext} dispatcher')
    for script in FASTBUILD.iterdir():
        if script.suffix in ('.bat', '.sh', '.ps1'):
            text = script.read_text(encoding='utf-8-sig')
            if script.suffix == '.ps1' or re.search(r'\b(?:powershell|pwsh)(?:\.exe)?\b|\.ps1\b', text, re.I):
                errors.append(f'Use cmd or bash: {script}')
            if 'settings.bak.gradle' in text:
                errors.append(f'{script} rewrites root settings')
    return errors


if __name__ == '__main__':
    errors = check_layout()
    if errors:
        sys.exit('\n'.join(errors))
    print(f'PASS: {len(TARGETS)} targets, source sets and fastbuild dispatch')
