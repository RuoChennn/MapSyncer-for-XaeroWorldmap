"""Compile focused production classes and run deterministic filesystem regressions."""
from pathlib import Path
import os
import subprocess
import sys
import shutil

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / 'cache/tmp/sync-feature-regressions'
WORK.mkdir(parents=True, exist_ok=True)
os.environ.update(TEMP=str(WORK), TMP=str(WORK), TMPDIR=str(WORK))
subprocess.run([sys.executable, '-B', str(ROOT / 'tests/regression/test_build_matrix.py')], check=True, cwd=ROOT)
subprocess.run([sys.executable, '-B', str(ROOT / 'tests/regression/test_client_session.py')],
               check=True, cwd=ROOT)
subprocess.run([sys.executable, '-B', str(ROOT / 'scripts/testing/core-regressions.py')], check=True)
JAVA_HOME = os.environ.get('JAVA_HOME')
JAVAC = str(Path(JAVA_HOME) / 'bin/javac') if JAVA_HOME else 'javac'
JAVA = str(Path(JAVA_HOME) / 'bin/java') if JAVA_HOME else 'java'
gradle_home = Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle'))
logging = list(gradle_home.glob('caches/modules-2/files-2.1/org.slf4j/slf4j-api/2.0.9/*/*.jar'))
if not logging:
    sys.exit('Build a target first: existing slf4j-api 2.0.9 cache required')
logging_copy = WORK / 'slf4j-api.jar'
shutil.copyfile(logging[0], logging_copy)
version = next(line.split('=', 1)[1].strip() for line in (ROOT / 'gradle.properties').read_text().splitlines()
               if line.startswith('mod_version='))
artifact = ROOT / 'output' / f'mapsyncer-{version}-fabric-1.21.jar'
if not artifact.is_file():
    sys.exit('Run build-target.bat fabric-1.21.1 first')
classes = WORK / 'classes'
classes.mkdir(exist_ok=True)
classpath = os.pathsep.join(map(str, [classes, artifact, logging_copy]))
sources = [
    'libs/common/src/main/java/com/mapsyncer/server/SyncRadiusPolicy.java',
    'libs/common/src/main/java/com/mapsyncer/server/McaTimestampCache.java',
    'libs/common/src/main/java/com/mapsyncer/server/ServerMapCache.java',
    'libs/common/src/main/java/com/mapsyncer/server/ServerSyncSession.java',
    'libs/common/src/main/java/com/mapsyncer/server/SyncDispatchBackpressure.java',
    'libs/common/src/main/java/com/mapsyncer/server/RegionSyncPolicy.java',
    'libs/common/src/main/java/com/mapsyncer/server/XaeroWriter.java',
    'libs/common/src/main/java/com/mapsyncer/util/DimensionPathMapping.java',
    'libs/common/src/main/java/com/mapsyncer/client/ServerMapCache.java',
    'libs/common/src/main/java/com/mapsyncer/client/ClientSyncWriteQueue.java',
    'libs/common/src/main/java/com/mapsyncer/client/XaeroMapDataHandler.java',
    'libs/common/src/main/java/com/mapsyncer/client/ClientHashManager.java',
    'libs/common/src/main/java/com/mapsyncer/client/ClientMapTargets.java',
    'libs/common/src/main/java/com/mapsyncer/client/ClientTimestampCache.java',
    'libs/platform-api/src/main/java/com/mapsyncer/network/payload/SyncRequestPayload.java',
    'libs/platform-api/src/main/java/com/mapsyncer/network/payload/SyncFlowControl.java',
    'libs/common/src/main/java/com/mapsyncer/client/ClientSyncSession.java',
    'tests/regression/SyncFeatureRegression.java',
    'libs/common/src/main/java/com/mapsyncer/server/ForcedMapOutput.java',
    'tests/regression/SharedXaeroCacheRegression.java',
    'tests/regression/ForcedMapOutputRegression.java',
    'tests/regression/LanSyncRegression.java',
    'libs/common/src/main/java/com/mapsyncer/client/HostMapFileWatcher.java',
    'libs/common/src/main/java/com/mapsyncer/client/HostMapUpdatePolicy.java',
    'libs/platform-api/src/main/java/com/mapsyncer/platform/XaeroHostMapRefresh.java',
    'tests/regression/xaero/map/file/RegionDetection.java',
    'tests/regression/HostSilentMapRegression.java',
    'libs/core/src/main/java/com/mapsyncer/mca/ChunkDataParser.java',
    'tests/regression/SyncBackpressureRegression.java',
    'tests/regression/ClientMapTargetsRegression.java',
    'libs/platform-api/src/main/java/com/mapsyncer/platform/XaeroReflectionHelper.java',
    'libs/common/src/main/java/com/mapsyncer/client/PendingRegionLoad.java',
    'tests/regression/XaeroReloadRegression.java',
]
subprocess.run([JAVAC, '--release', '17', '-encoding', 'UTF-8', '-cp', classpath,
                '-d', str(classes), *[str(ROOT / source) for source in sources]], check=True, cwd=ROOT)
fixtures = WORK / 'fixtures'
if fixtures.exists():
    assert fixtures.resolve().is_relative_to((ROOT / 'cache').resolve())
    shutil.rmtree(fixtures)
subprocess.run([JAVA, '-Djava.io.tmpdir=' + str(WORK), '-cp', classpath,
                'SyncFeatureRegression', str(fixtures)], check=True, cwd=ROOT)
subprocess.run([JAVA, '-Djava.io.tmpdir=' + str(WORK), '-cp', classpath,
                'SharedXaeroCacheRegression', str(fixtures / 'shared-xaero')], check=True, cwd=ROOT)
subprocess.run([JAVA, '-Djava.io.tmpdir=' + str(WORK), '-cp', classpath,
                'LanSyncRegression', str(fixtures / 'lan-host')], check=True, cwd=ROOT)
subprocess.run([JAVA, '-Djava.io.tmpdir=' + str(WORK), '-cp', classpath,
                'com.mapsyncer.server.ForcedMapOutputRegression', str(fixtures / 'forced-map')], check=True, cwd=ROOT)
subprocess.run([JAVA, '-Djava.io.tmpdir=' + str(WORK), '-cp', classpath,
                'HostSilentMapRegression', str(fixtures / 'host-silent')], check=True, cwd=ROOT)
subprocess.run([JAVA, '-Djava.io.tmpdir=' + str(WORK), '-cp', classpath,
                'com.mapsyncer.client.SyncBackpressureRegression', str(fixtures / 'sync-backpressure')],
               check=True, cwd=ROOT)
subprocess.run([JAVA, '-Djava.io.tmpdir=' + str(WORK), '-cp', classpath,
                'com.mapsyncer.client.ClientMapTargetsRegression', str(fixtures / 'map-targets')],
               check=True, cwd=ROOT)
subprocess.run([JAVA, '-cp', classpath, 'XaeroReloadRegression'], check=True, cwd=ROOT)
