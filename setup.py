"""Build a fresh local node folder. Existing installations are never changed."""
import hashlib, urllib.request, secrets, pathlib, os, shutil, sys
from pathlib import Path
root=Path(__file__).resolve().parent
assets={
'../Lavalink.jar':('https://github.com/lavalink-devs/Lavalink/releases/download/4.1.1/Lavalink.jar','651ff960381bce202a391f1f7b1dda333c9b3e62f2fca386b4d335d998ffb6d8')}
def run():
    dest=root/'node'
    if dest.exists():sys.exit('node already exists. Keep it and extract the ZIP in a fresh folder.')
    import tempfile
    with tempfile.TemporaryDirectory(dir=root) as tmp:
        files=Path(tmp)/'plugins'
        files.mkdir()
        for name,(url,digest) in assets.items():
            print('Downloading', name,flush=True)
            target=files/name
            with urllib.request.urlopen(url,timeout=120) as response,target.open('wb') as f:
                shutil.copyfileobj(response,f)
            if hashlib.sha256(target.read_bytes()).hexdigest()!=digest:
                sys.exit('Checksum mismatch for '+name+'. No installation created.')
        shutil.copy2(root/'Sounds-0.7.0.jar',files)
        cfg=Path(tmp)/'application.yml'
        cfg.write_text((root/'application.example.yml').read_text().replace('${LAVALINK_SERVER_PASSWORD}',secrets.token_urlsafe(32)))
        os.chmod(cfg,0o600)
        Path(tmp).rename(dest)
    print('Ready. Password in node/application.yml. Run cd node then java -jar Lavalink.jar')
if __name__=='__main__':run()
