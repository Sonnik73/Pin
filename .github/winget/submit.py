"""Prepare and submit WinGet updates for the published Windows build of Pin."""

import argparse
import hashlib
import json
import re
import shutil
import subprocess
from datetime import datetime
from pathlib import Path
from urllib.request import urlopen

import jsonschema
import yaml


REPO = "Sonnik73/Pin"
CATALOG = "microsoft/winget-pkgs"
FORK = "Sonnik73/winget-pkgs"
PACKAGE = "Sonnik.Pin"
PACKAGE_PATH = "manifests/s/Sonnik/Pin"
BUILD_WORKFLOW_ID = 403088651
VERSION = re.compile(r"[0-9]+(?:\.[0-9]+){1,3}")
GUID = re.compile(r"\{[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}\}")
MANIFESTS = {
    f"{PACKAGE}.yaml": "version",
    f"{PACKAGE}.installer.yaml": "installer",
    f"{PACKAGE}.locale.en-US.yaml": "defaultLocale",
    f"{PACKAGE}.locale.ru-RU.yaml": "locale",
}


def api(endpoint, *, method="GET", data=None, raw=False, missing=False):
    command = ["gh", "api", "--method", method, endpoint]
    if raw:
        command += ["-H", "Accept: application/vnd.github.raw+json"]
    if data is not None:
        command += ["--input", "-"]
    response = subprocess.run(
        command, input=json.dumps(data) if data is not None else None,
        capture_output=True, text=True, timeout=60,
    )
    if response.returncode:
        if missing and "HTTP 404" in response.stderr:
            return None
        raise RuntimeError(f"GitHub {method} {endpoint}: {response.stderr.strip()}")
    return response.stdout if raw else json.loads(response.stdout)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def version_key(version):
    parts = tuple(map(int, version.split(".")))
    return (*parts, *([0] * (4 - len(parts))))


def catalog_versions():
    entries = api(f"repos/{CATALOG}/contents/{PACKAGE_PATH}?ref=master")
    return [entry["name"] for entry in entries if entry["type"] == "dir" and VERSION.fullmatch(entry["name"])]


def branch_name(version):
    return f"sonnik-pin-{version}"


def existing_update(version):
    if any(version_key(item) == version_key(version) for item in catalog_versions()):
        return f"https://github.com/{CATALOG}/tree/master/{PACKAGE_PATH}"
    previous_prs = api(f"repos/{CATALOG}/pulls?state=all&base=master&head=Sonnik73:{branch_name(version)}")
    if previous_prs:
        return previous_prs[0]["html_url"]
    # Check updates from other forks, too. Never search for version substrings such as 1.4 in 1.46.
    result = api(f"search/issues?q=repo:{CATALOG}+is:pr+is:open+in:title+%22{PACKAGE}%22&per_page=100")
    require(not result["incomplete_results"] and result["total_count"] <= 100, "Open PR search was incomplete")
    for pr in result["items"]:
        if version_key(version) in (version_key(number) for number in VERSION.findall(pr["title"])):
            return pr["html_url"]
    return None


def release_input(tag, run_id):
    ref = tag
    run = None
    if run_id:
        run = api(f"repos/{REPO}/actions/runs/{run_id}")
        require(
            run["workflow_id"] == BUILD_WORKFLOW_ID and run["head_branch"] == "main"
            and run["head_repository"]["full_name"] == REPO and run["conclusion"] == "success"
            and run["event"] in ("push", "workflow_dispatch"),
            "Expected a successful Build APK from Pin main",
        )
        jobs = api(f"repos/{REPO}/actions/runs/{run_id}/jobs?per_page=100")["jobs"]
        require(any(job["name"] == "release" and job["conclusion"] == "success" for job in jobs),
                "The build did not complete the release job")
        ref = run["head_sha"]
    if not ref:
        ref = api(f"repos/{REPO}/releases/latest")["tag_name"]
    require(run is not None or (ref.startswith("v") and VERSION.fullmatch(ref[1:])),
            "Expected a stable tag such as v1.46")
    props = api(f"repos/{REPO}/contents/gradle.properties?ref={ref}", raw=True)
    version = re.search(r"^appVersion=([^\s]+)", props, re.MULTILINE)[1]
    code = re.search(r"^appVersionCode=([0-9]+)$", props, re.MULTILINE)[1]
    require(VERSION.fullmatch(version) and (run or ref == f"v{version}"), "Release version does not match Pin's version")
    release = api(f"repos/{REPO}/releases/tags/v{version}")
    require(not release["draft"] and not release["prerelease"] and release["published_at"],
            "Release must already be published and stable")
    published = datetime.fromisoformat(release["published_at"])
    if run:
        require(published >= datetime.fromisoformat(run["run_started_at"]), "This Pin release predates the build run")
    name = f"Pin-{version}.msi"
    candidates = [asset for asset in release["assets"] if asset["name"] == name and asset["state"] == "uploaded"]
    require(len(candidates) == 1, f"Expected one published installer named {name}")
    installer = candidates[0]
    expected_url = f"https://github.com/{REPO}/releases/download/v{version}/{name}"
    require(installer["browser_download_url"] == expected_url, "Unexpected installer URL")
    return version, code, published.date().isoformat(), release["html_url"], installer


def msi_properties(path):
    summary = subprocess.check_output(["msiinfo", "suminfo", str(path)], text=True, timeout=30)
    require(re.search(r"^Template:\s*x64(?:;|$)", summary, re.MULTILINE | re.IGNORECASE), "Expected an x64 MSI")
    table = subprocess.check_output(["msiinfo", "export", str(path), "Property"], text=True, timeout=30)
    properties = dict(line.split("\t", 1) for line in table.splitlines()[3:] if "\t" in line)
    require(properties.get("ProductName") == "Pin", "Unexpected MSI product name")
    for field in ("ProductCode", "UpgradeCode"):
        require(GUID.fullmatch(properties.get(field, "")), f"Invalid MSI {field}")
    return properties


def prepare(args):
    version, code, release_date, release_url, asset = release_input(args.tag, args.run_id)
    if args.run_id and (existing := existing_update(version)):
        print(f"WinGet {version} already has a manifest or PR: {existing}")
        return
    previous = max((item for item in catalog_versions() if version_key(item) < version_key(version)), key=version_key)
    args.output.mkdir(parents=True, exist_ok=True)
    path = args.msi or args.output / asset["name"]
    if args.msi is None:
        with urlopen(asset["browser_download_url"], timeout=30) as response, path.open("wb") as file:
            shutil.copyfileobj(response, file)
    with path.open("rb") as file:
        actual = hashlib.file_digest(file, "sha256").hexdigest()
    require(asset.get("digest") == f"sha256:{actual}" and path.stat().st_size == asset["size"],
            "MSI does not match the GitHub Releases digest or size")
    props = msi_properties(path)
    display_version = props["ProductVersion"]
    require(display_version == f"1.0.{code}", "MSI ProductVersion does not match the Pin build code")
    documents = {}
    for filename, manifest_type in MANIFESTS.items():
        old = api(f"repos/{CATALOG}/contents/{PACKAGE_PATH}/{previous}/{filename}?ref=master", raw=True)
        document = yaml.safe_load(old)
        require(document["PackageIdentifier"] == PACKAGE and document["ManifestType"] == manifest_type,
                f"Unexpected WinGet template: {filename}")
        document["PackageVersion"] = version
        if manifest_type in ("defaultLocale", "locale"):
            document.pop("ReleaseNotes", None)
            document["ReleaseNotesUrl"] = release_url
        if manifest_type == "installer":
            document["ReleaseDate"] = release_date
            require(len(document["Installers"]) == 1 and document["Scope"] == "user"
                    and document["InstallerType"] == "wix", "WinGet template no longer describes the per-user WiX MSI")
            installer = document["Installers"][0]
            require(installer["Architecture"] == "x64", "Unexpected WinGet installer architecture")
            registration = installer["AppsAndFeaturesEntries"][0]
            require(registration["UpgradeCode"].upper() == props["UpgradeCode"].upper(), "MSI UpgradeCode changed")
            installer.update(InstallerUrl=asset["browser_download_url"], InstallerSha256=actual.upper(),
                             ProductCode=props["ProductCode"].upper())
            registration.update(DisplayVersion=display_version, UpgradeCode=props["UpgradeCode"].upper())
        schema_version = document["ManifestVersion"]
        require(VERSION.fullmatch(schema_version), "Invalid schema version in the catalog template")
        schema_name = f"winget-manifest.{manifest_type}.{schema_version}"
        schema_path = f"schemas/JSON/manifests/v{schema_version}/manifest.{manifest_type}.{schema_version}.json"
        schema = json.loads(api(f"repos/microsoft/winget-cli/contents/{schema_path}", raw=True))
        jsonschema.validate(document, schema)
        data = yaml.safe_dump(document, allow_unicode=True, sort_keys=False, width=1000)
        require(yaml.safe_load(data) == document, f"YAML write/read mismatch: {filename}")
        documents[filename] = f"# yaml-language-server: $schema=https://aka.ms/{schema_name}.schema.json\n\n{data}"
        (args.output / filename).write_text(documents[filename], encoding="utf-8")
    package_info = {"version": version, "release": release_url, "display_version": display_version, "manifests": documents}
    (args.output / "submission.json").write_text(json.dumps(package_info, ensure_ascii=False), encoding="utf-8")
    print(f"Validated {len(documents)} manifests for {PACKAGE} {version}, MSI ProductVersion {display_version}")


def submit(bundle):
    require(api("user")["login"].casefold() == "sonnik73", "WinGet updates must use the existing Sonnik73 maintainer account")
    package = json.loads((bundle / "submission.json").read_text(encoding="utf-8"))
    version = package["version"]
    require(VERSION.fullmatch(version) and package["release"] == f"https://github.com/{REPO}/releases/tag/v{version}",
            "Unexpected submission version or URL")
    require(package["manifests"].keys() == MANIFESTS.keys(), "Unexpected manifest files")
    if existing := existing_update(version):
        print(f"WinGet {version} already has a manifest or PR: {existing}")
        return
    path = f"{PACKAGE_PATH}/{version}"
    branch = branch_name(version)
    title = f"Update: {PACKAGE} to {version}"
    if not api(f"repos/{FORK}/git/ref/heads/{branch}", missing=True):
        parent = api(f"repos/{CATALOG}/git/ref/heads/master")["object"]["sha"]
        base_tree = api(f"repos/{CATALOG}/git/commits/{parent}")["tree"]["sha"]
        tree = [{"path": f"{path}/{name}", "mode": "100644", "type": "blob", "content": content}
                for name, content in package["manifests"].items()]
        result = api(f"repos/{FORK}/git/trees", method="POST", data={"base_tree": base_tree, "tree": tree})
        commit = api(f"repos/{FORK}/git/commits", method="POST",
                     data={"message": title, "parents": [parent], "tree": result["sha"]})
        api(f"repos/{FORK}/git/refs", method="POST", data={"ref": f"refs/heads/{branch}", "sha": commit["sha"]})
    else:
        for name, content in package["manifests"].items():
            current = api(f"repos/{FORK}/contents/{path}/{name}?ref={branch}", raw=True)
            require(current == content, f"Existing fork branch differs at {name}")
    changes = api(f"repos/{CATALOG}/compare/master...Sonnik73:{branch}")["files"]
    require({item["filename"] for item in changes if item["status"] == "added"}
            == {f"{path}/{name}" for name in MANIFESTS} and len(changes) == len(MANIFESTS),
            "The fork branch changes more than the four new manifest files")
    if existing := existing_update(version):
        print(f"WinGet {version} already has a manifest or PR: {existing}")
        return
    body = (
        f"## 📖 Description\n\nUpdates Pin to [{version}]({package['release']}) using the official Windows x64 MSI. "
        f"The MSI declares ProductVersion `{package['display_version']}`. "
        "The existing per-user install scope and the English and Russian locales are preserved.\n\n"
        "## ✅ Checklist\n\n- [x] Contributor License Agreement signed for the submitting account\n\n"
        "## 📦 Manifest Checklist\n\n- [x] Checked for an existing update PR\n"
        "- [x] Changes only the manifest set for one package and version\n"
        "- [ ] Ran `winget validate` on Windows\n- [ ] Tested installation via `winget install`\n"
        "- [x] Validated all four documents against the official JSON schemas and checked the MSI metadata and SHA-256\n"
    )
    pr = api(f"repos/{CATALOG}/pulls", method="POST",
             data={"title": title, "body": body, "head": f"Sonnik73:{branch}", "base": "master"})
    print(pr["html_url"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_subparsers(dest="mode", required=True)
    preparation = modes.add_parser("prepare")
    selection = preparation.add_mutually_exclusive_group()
    selection.add_argument("--tag")
    selection.add_argument("--run-id", type=int)
    preparation.add_argument("--output", type=Path, required=True)
    preparation.add_argument("--msi", type=Path)
    modes.add_parser("submit").add_argument("bundle", type=Path)
    args = parser.parse_args()
    if args.mode == "prepare":
        prepare(args)
    else:
        submit(args.bundle)


if __name__ == "__main__":
    main()
