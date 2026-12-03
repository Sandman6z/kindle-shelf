from pathlib import Path
from sys import argv
from zipfile import ZIP_DEFLATED, ZipFile


apk, dex_directory, *libraries = map(Path, argv[1:])
with ZipFile(apk, "a", ZIP_DEFLATED) as output:
    for dex in sorted(dex_directory.glob("classes*.dex")):
        output.write(dex, dex.name)
    bundled = set(output.namelist())
    for library in libraries:
        with ZipFile(library) as archive:
            for name in ("LICENSE.md", "NOTICE.md"):
                source = f"META-INF/{name}"
                if source in archive.namelist():
                    output.writestr(f"META-INF/licenses/{library.stem}/{name}", archive.read(source))
            for resource in archive.namelist():
                if resource in bundled or not resource.startswith(
                    ("META-INF/javamail", "META-INF/mailcap", "META-INF/mimetypes")
                ):
                    continue
                output.writestr(resource, archive.read(resource))
                bundled.add(resource)
