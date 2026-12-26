"""Downloads the newest Sodium and Sodium Extra for the in-game test. Loom refuses jars made with a newer Loom, so that note is taken out."""
import io, json, os, re, sys, urllib.parse, urllib.request, zipfile

def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "endless-horizon-ci"})).read()

os.makedirs("testmods", exist_ok=True)
for mod in ["sodium", "sodium-extra"]:
    q = urllib.parse.urlencode({"game_versions": '["1.21.11"]', "loaders": '["fabric"]'})
    v = next(v for v in json.loads(get(f"https://api.modrinth.com/v2/project/{mod}/version?{q}")) if v["version_type"] == "release")
    f = next((f for f in v["files"] if f["primary"]), v["files"][0])
    out = zipfile.ZipFile(f"testmods/{mod}.jar", "w", zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(io.BytesIO(get(f["url"]))) as z:
        for n in z.namelist():
            d = z.read(n)
            if n == "META-INF/MANIFEST.MF":
                d = re.sub(rb"Fabric-Loom-Version: [^\r\n]*\r?\n", b"", d)
            out.writestr(n, d)
    out.close()
    print(mod, v["version_number"])
