"""Fast checks for the build planner and a simulated new release."""
from pathlib import Path
import os
import subprocess
import shutil
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts/fastbuild'))
from matrix import TARGETS, affected, select
from scaffold import create, plan


class BuildMatrix(unittest.TestCase):
    def test_library_offline(self):
        bash = shutil.which('bash')
        if os.name == 'nt':
            git = shutil.which('git')
            bash = Path(git).resolve().parents[1] / 'bin/bash.exe' if git else None
        if not bash or not Path(bash).is_file():
            self.skipTest('Bash unavailable')
        work = ROOT / 'cache/tmp/architecture-tests'
        work.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=work) as directory:
            root = Path(directory)
            script = Path('scripts/fastbuild/build-target.sh')
            (root / script.parent).mkdir(parents=True)
            shutil.copyfile(ROOT / script, root / script)
            (root / 'gradlew').write_text('printf "%s\\n" "$@"\n', encoding='utf8', newline='\n')
            for target in ('core', 'platform-api'):
                for flags in ([], ['--offline']):
                    actual = subprocess.check_output([bash, script.as_posix(), target, *flags],
                                                     cwd=root, text=True).splitlines()
                    self.assertEqual(['-PmapsyncerTargets=libs', f':libs:{target}:build', *flags], actual)

    @unittest.skipUnless(os.name == 'nt', 'Windows setup script')
    def test_setup_forwards_detected_jdks(self):
        work = ROOT / 'cache/tmp/architecture-tests'
        work.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=work) as directory:
            root = Path(directory)
            env = {k: v for k, v in os.environ.items() if not k.upper().startswith('JAVA_HOME')}
            # Windows can restore ProgramFiles from ProgramW6432 at process creation.
            (root / 'probe.bat').write_text(
                '@echo off\nset "ProgramFiles=%CD%\\Program Files"\n'
                'set "ProgramFiles(x86)=%ProgramFiles%"\ncall scripts\\setup-deps.bat -SkipJdk -NoPause\n')
            for version in (17, 21, 25):
                exe = root / f'Program Files/Java/jdk-{version}.0/bin/java.exe'
                exe.parent.mkdir(parents=True)
                exe.touch()
            for file in ('scripts/setup-deps.bat', 'scripts/fastbuild/build.py',
                         'scripts/fastbuild/matrix.py', 'gradle/versions.toml'):
                (root / file).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(ROOT / file, root / file)
            (root / 'gradlew.bat').write_text('@exit /b 0\n')
            launcher = root / 'gradle-8.9/bin/gradle.bat'
            launcher.parent.mkdir(parents=True)
            launcher.write_text('@echo %JAVA_HOME%>>forge-homes.txt\n@exit /b 0\n')
            subprocess.run(['cmd', '/d', '/c', 'probe.bat'],
                           cwd=root, env=env, check=True, stdout=subprocess.DEVNULL)
            homes = (root / 'forge-homes.txt').read_bytes().splitlines()
            self.assertEqual([b'jdk-17.0', b'jdk-21.0'], [line.split(b'\\')[-1] for line in homes])

    def test_scope(self):
        self.assertEqual([], affected(['README.md']))
        self.assertEqual(set(TARGETS), set(affected(['libs/common/src/main/java/A.java'])))
        self.assertEqual(set(TARGETS), set(affected(['gradle/versions.toml'])))
        self.assertEqual(select('fabric-1.21.1'), affected(['mc-1.21.1/fabric/build.gradle']))
        for row in TARGETS.values():
            for base in row['shared']:
                expected = {key for key, r in TARGETS.items() if base in r['shared']}
                self.assertEqual(expected, set(affected([base + '/src/main/java/A.java'])))
        with self.assertRaises(ValueError):
            select('unknown')

    def test_new_anchor(self):
        work = ROOT / 'cache/tmp/architecture-tests'
        work.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=work) as directory, patch.dict(TARGETS):
            root = Path(directory)
            for key in select('26.4'):
                template = TARGETS[key]
                base = template['project']
                (root / base).mkdir(parents=True)
                shutil.copyfile(ROOT / base / 'build.gradle', root / base / 'build.gradle')
                shutil.copytree(ROOT / base / 'src/main', root / base / 'src/main')
                anchor = '26.99'
                target = template['loader'] + '-' + anchor
                TARGETS[target] = dict(template, anchor=anchor, target=target,
                                       project=base.replace('26.4', anchor))
            files = plan(anchor, '26.4', root)
            self.assertFalse((root / 'mc-26.99').exists())
            create(files)
            self.assertEqual(2, len(list((root / 'mc-26.99').glob('*/build.gradle'))))
            self.assertFalse(list((root / 'mc-26.99').rglob('*.java')))
            for path in ('fabric/src/main/resources/fabric.mod.json',
                         'neoforge/src/main/resources/META-INF/neoforge.mods.toml'):
                self.assertTrue((root / 'mc-26.99' / path).is_file())
            with self.assertRaises(FileExistsError):
                plan(anchor, '26.4', root)
            with self.assertRaises(ValueError):
                plan(anchor, '1.21.1', root)

    def test_26_api_changes(self):
        for anchor, config, integer in (
                ('26.1', 'SERVER', 'brigadier'), ('26.2', 'SERVER', 'brigadier'),
                ('26.3', 'SYNCED', 'brigadier'), ('26.4', 'SYNCED', 'minecraft')):
            for key in select(anchor):
                row = TARGETS[key]
                self.assertEqual(integer, row['integer_argument'])
                if row['loader'] == 'neoforge':
                    self.assertEqual(config, row['neo_config_type'])


if __name__ == '__main__':
    unittest.main()
