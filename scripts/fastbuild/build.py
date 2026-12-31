"""Run compatible Gradle targets together, without rewriting repository files."""
from collections import defaultdict
from pathlib import Path
import os
import shutil
import subprocess
import sys

from matrix import ROOT, TARGETS, select

WINDOWS = os.name == 'nt'


def environment(jdk):
    env = dict(os.environ, MAPSYNCER_PYTHON=sys.executable)
    home = env.get(f'JAVA_HOME_{jdk}_X64') or env.get(f'JAVA_HOME_{jdk}')
    if not home and WINDOWS:
        choices = sorted(Path('C:/Program Files/Eclipse Adoptium').glob(f'jdk-{jdk}.*'))
        if choices:
            home = str(choices[-1])
    if home:
        env['JAVA_HOME'] = home
        env['PATH'] = str(Path(home) / 'bin') + os.pathsep + env['PATH']
    return env


def build(profile, targets, offline, prefetch):
    forge = profile.startswith('forge')
    jdk = TARGETS[targets[0]]['jdk'] if forge else 25
    env = environment(jdk)
    launcher = 'gradle-8.9/bin/gradle' if forge else 'gradlew'
    cmd = [str(ROOT / (launcher + '.bat'))] if WINDOWS else ['bash', launcher]
    cmd += ['-PmapsyncerProfile=' + profile, '-PmapsyncerTargets=' + ','.join(targets),
            '--project-cache-dir',
            'cache/gradle-project-cache/' + profile, '-x', 'test']
    if offline:
        cmd.append('--offline')
        if forge:
            cmd.append('-Dnet.minecraftforge.gradle.check.certs=false')
    if forge:
        cmd.append('--no-daemon')
    for key in targets:
        project = ':' + TARGETS[key]['project'].replace('/', ':')
        cmd.extend([project + ':compileJava'] if prefetch else [project + ':clean', project + ':build'])
    print(f'Building {profile}: {", ".join(targets)}', flush=True)
    subprocess.run(cmd, cwd=ROOT, env=env, check=True)
    if prefetch:
        return
    output = ROOT / 'output'
    output.mkdir(exist_ok=True)
    version = next(line.split('=', 1)[1].strip() for line in
                   (ROOT / 'gradle.properties').read_text(encoding='utf8').splitlines()
                   if line.startswith('mod_version='))
    for key in targets:
        row = TARGETS[key]
        name = f"mapsyncer-{version}-{row['loader']}-{row['jar_suffix']}.jar"
        shutil.copy2(ROOT / row['project'] / 'build/libs' / name, output / name)
        print(f'Collected {name}', flush=True)


def main(args):
    selector, *flags = args
    offline = os.getenv('MAPSYNCER_BUILD_OFFLINE') == '1' or bool(os.getenv('GRADLE_OFFLINE'))
    prefetch = '--prefetch' in flags
    for flag in flags:
        if flag.lower() in ('-offline', '--offline'):
            offline = True
        elif flag.lower() not in ('-clean', '-notest', '--prefetch', '--skip-forge'):
            raise SystemExit(f'Unknown flag: {flag}')
    groups = defaultdict(list)
    for key in dict.fromkeys(key for item in selector.split(',') for key in select(item)):
        if '--skip-forge' in flags and TARGETS[key]['loader'] == 'forge':
            continue
        groups[TARGETS[key]['profile']].append(key)
    for profile, targets in groups.items():
        build(profile, targets, offline, prefetch)


if __name__ == '__main__':
    try:
        main(sys.argv[1:])
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
