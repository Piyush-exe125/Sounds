"""Build a fresh private node folder. Existing installations are never changed."""
import hashlib, urllib.request, secrets, pathlib, os, shutil, sys
from pathlib import Path
root=Path(__file__).resolve().parent
maven='https://maven.lavalink.dev/releases/'
jit='https://jitpack.io/com/github/'
assets={
'youtube-plugin-1.18.2.jar':(maven+'dev/lavalink/youtube/youtube-plugin/1.18.2/youtube-plugin-1.18.2.jar','fc1128b606b54fda124b78d261c3878198116028baf00f7bd014f44bab95d77d'),
'lavasrc-plugin-4.8.3.jar':(maven+'com/github/topi314/lavasrc/lavasrc-plugin/4.8.3/lavasrc-plugin-4.8.3.jar','4ec389bdae64fd381ee62fcdb902e15d9402823b1ad0b982bd5633619a07c1b3'),
'NothingLink-v1.0.6.jar':(jit+'Ankush26030/NothingLink/v1.0.6/NothingLink-v1.0.6.jar','3559405f213b0f766265f0645a09fad9ab4ae6112ce8c7bd530d40ed50c5e19a'),
'slugyzeon-plugin-4.4.7.jar':(jit+'xylen-py/SlugYZeon/slugyzeon-plugin/4.4.7/slugyzeon-plugin-4.4.7.jar','85bef94303f136178238bc0424b9668d6fba1a781f2cfdec4a5ec925bbcb4093'),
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
        shutil.copy2(root/'Sounds-0.2.0.jar',files)
        cfg=Path(tmp)/'application.yml'
        cfg.write_text((root/'application.example.yml').read_text().replace('${LAVALINK_SERVER_PASSWORD}',secrets.token_urlsafe(32)))
        os.chmod(cfg,0o600)
        Path(tmp).rename(dest)
    print('Ready. Password in node/application.yml. Run cd node then java -jar Lavalink.jar')
if __name__=='__main__':run()
