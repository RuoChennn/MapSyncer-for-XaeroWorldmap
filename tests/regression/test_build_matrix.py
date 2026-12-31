"""Fast checks for the build planner and a simulated new release."""
from pathlib import Path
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
