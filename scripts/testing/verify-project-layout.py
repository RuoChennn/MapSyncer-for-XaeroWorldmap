"""Check that loader adapters and Windows build entry points match the version matrix."""
from pathlib import Path
import re
import tomllib

ROOT = Path(__file__).resolve().parents[2]
FASTBUILD = ROOT / "scripts/fastbuild"
LOADER_PROJECT = re.compile(r"mc-(\d+(?:\.\d+)+)/(fabric|forge|neoforge|paper)")
SOURCE_PATH = re.compile(r'["\x27].*?/(libs/(?:common|mc-[^/]+))/src/main/(java|resources)["\x27]')
BATCH_TARGET = re.compile(r"(?<!\S)(?:fabric|forge|neoforge)-\d+(?:\.\d+)+(?!\S)")
POWERSHELL = re.compile(r"\b(?:powershell|pwsh)(?:\.exe)?\b|\.ps1\b", re.IGNORECASE)


def active_lines(path):
    return "\n".join(line for line in path.read_text(encoding="utf-8-sig").splitlines()
                     if not line.lstrip().lower().startswith(("#", "//", "rem ", "::")))


def check_layout():
    errors = []
    matrix = tomllib.loads((ROOT / "gradle/versions.toml").read_text(encoding="utf-8"))
    common = matrix["common"]["path"]
    projects = {}
    for row in matrix.values():
        for adapter in row.get("glue", ()):
            match = LOADER_PROJECT.fullmatch(adapter)
            if match is None:
                errors.append(f"Invalid loader project in version matrix: {adapter}")
                continue
            version, loader = match.groups()
            if version.startswith("26.") and loader == "forge":
                errors.append(f"Unsupported Forge version: {version}")
            if adapter in projects:
                errors.append(f"Loader project appears twice in version matrix: {adapter}")
            projects[adapter] = row["path"], f"{loader}-{version}"

    actual = {
        build.parent.relative_to(ROOT).as_posix()
        for build in ROOT.glob("mc-*/*/build.gradle")
        if LOADER_PROJECT.fullmatch(build.parent.relative_to(ROOT).as_posix())
    }
    for adapter in sorted(actual - projects.keys()):
        errors.append(f"Loader project missing from gradle/versions.toml: {adapter}")
    for shared in ROOT.glob("mc-*/shared"):
        if shared.exists():
            errors.append(f"Move shared sources into libs/common or the version anchor: {shared.relative_to(ROOT)}")

    targets = set()
    for adapter, (anchor, target) in sorted(projects.items()):
        if target.startswith("paper-"):
            build = ROOT / adapter / "build.gradle"
            if not build.is_file() or "gradle/paper.gradle" not in active_lines(build):
                errors.append(f"{adapter}: missing shared Paper build")
            if not (ROOT / anchor / "src/main/java").is_dir() or (ROOT / adapter / "src/main/java").exists():
                errors.append(f"{adapter}: expected shared Java sources")
            continue
        targets.add(target)
        build = ROOT / adapter / "build.gradle"
        if not build.is_file():
            errors.append(f"Missing loader project: {adapter}")
        else:
            expected = {(path, kind) for path in (common, anchor) for kind in ("java", "resources")}
            sources = set(SOURCE_PATH.findall(active_lines(build)))
            if sources != expected:
                errors.append(f"{adapter}: missing shared source dirs {sorted(expected - sources)}, "
                              f"unexpected {sorted(sources - expected)}")
        if not (FASTBUILD / f"build-{target}.bat").is_file():
            errors.append(f"Missing fastbuild target: {target}")

    all_targets = set(BATCH_TARGET.findall(active_lines(FASTBUILD / "build-all.bat")))
    if all_targets != targets:
        errors.append(f"build-all.bat: missing targets {sorted(targets - all_targets)}, "
                      f"unexpected {sorted(all_targets - targets)}")
    for script in FASTBUILD.iterdir():
        if script.suffix.lower() == ".ps1" or (
                script.suffix in {".bat", ".sh"} and POWERSHELL.search(active_lines(script))):
            errors.append(f"Use cmd or bash in fastbuild: {script.relative_to(ROOT)}")
    return errors


if __name__ == "__main__":
    errors = check_layout()
    if errors:
        raise SystemExit("\n".join(errors))
    print("PASS: version matrix, shared source paths and fastbuild targets")
