"""Create missing target directories from an explicitly selected compatible anchor."""
import argparse
import re

from matrix import ROOT, TARGETS, select


def plan(anchor, donor, root=ROOT):
    for version in (anchor, donor):
        if not re.fullmatch(r'\d+(?:\.\d+)+', version):
            raise ValueError(f'Expected a version anchor, got {version!r}')
    result = {}
    for key in select(anchor):
        row = TARGETS[key]
        template = TARGETS[f"{row['loader']}-{donor}"]
        if (row['shared'], row['profile'], row['jdk']) != (
                template['shared'], template['profile'], template['jdk']):
            raise ValueError(f'{key}: incompatible source sets, profile or JDK')
        if not row.get('loader_group'):
            raise ValueError(f'{key}: only targets with shared loader sources support scaffolding')
        base = root / template['project']
        dest = root / row['project']
        if dest.exists() or dest.is_symlink() or dest.parent.is_symlink() or dest.parent.resolve().parent != root.resolve():
            raise FileExistsError(f'Refusing to replace or redirect {dest}')
        for file in [base / 'build.gradle', *sorted((base / 'src/main').rglob('*'))]:
            if file.is_symlink():
                raise ValueError(f'Unexpected link: {file}')
            if file.is_dir():
                continue
            data = file.read_bytes()
            if file.suffix == '.java':
                text = data.decode('utf-8')
                if file.name.endswith('Platform.java'):
                    text = text.replace(donor, anchor)
                    text = re.sub(r'（协议 \d+）', '', text)
                data = text.encode('utf-8')
            result[dest / file.relative_to(base)] = data
    return result


def create(files):
    for path, data in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open('xb') as output:
            output.write(data)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('anchor', help='New anchor already declared in gradle/versions.toml')
    parser.add_argument('--from', dest='donor', required=True, help='Compatible existing anchor')
    parser.add_argument('--write', action='store_true', help='Default is preview only')
    args = parser.parse_args()
    files = plan(args.anchor, args.donor)
    for path in files:
        print(path.relative_to(ROOT))
    if args.write:
        create(files)
    print('Check command registration, config type, metadata and pack format before building.')
