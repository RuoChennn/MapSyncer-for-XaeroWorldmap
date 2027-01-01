"""Standalone Java 17 checks, no installed game or Fabric JAR needed."""
from pathlib import Path
import os
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
work = root / 'cache/tmp/core-regressions'
work.mkdir(parents=True, exist_ok=True)
jdk = Path(os.environ['JAVA_HOME']) / 'bin' if os.environ.get('JAVA_HOME') else Path()
with tempfile.TemporaryDirectory(dir=work) as temp:
    subprocess.run([jdk / 'javac', '--release', '17', '-encoding', 'UTF-8', '-d', temp,
                    '-sourcepath', 'libs/core/src/main/java',
                    'libs/common/src/main/java/com/mapsyncer/client/ServerMapCache.java',
                    'libs/common/src/main/java/com/mapsyncer/util/PropertiesHelper.java',
                    'tests/regression/ServerMapCacheRegression.java',
                    'tests/regression/ChunkStatusRegression.java'], cwd=root, check=True)
    for test in ('ChunkStatusRegression', 'com.mapsyncer.client.ServerMapCacheRegression'):
        subprocess.run([jdk / 'java', '-cp', temp, test, temp], cwd=root, check=True)
