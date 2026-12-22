import zipfile as z,glob,os,sys,urllib.request,hashlib
from pathlib import Path
out=Path(sys.argv[1])
cache=out.parent/'providers'
cache.mkdir(exist_ok=True)
maven='https://maven.lavalink.dev/releases/'
jit='https://jitpack.io/com/github/'
assets={
'youtube-plugin-f45bbb7aebfcbc1c553769e04af6cd43afa8b7c3.jar':('https://maven.lavalink.dev/snapshots/dev/lavalink/youtube/youtube-plugin/f45bbb7aebfcbc1c553769e04af6cd43afa8b7c3/youtube-plugin-f45bbb7aebfcbc1c553769e04af6cd43afa8b7c3.jar','b0525dbc04d7d6204877dff299bc3cf087aaf5a2909c2186b18b7bf0662789c5'),
'lavasrc-plugin-4.8.3.jar':(maven+'com/github/topi314/lavasrc/lavasrc-plugin/4.8.3/lavasrc-plugin-4.8.3.jar','4ec389bdae64fd381ee62fcdb902e15d9402823b1ad0b982bd5633619a07c1b3'),
'slugyzeon-plugin-4.4.7.jar':(jit+'xylen-py/SlugYZeon/slugyzeon-plugin/4.4.7/slugyzeon-plugin-4.4.7.jar','85bef94303f136178238bc0424b9668d6fba1a781f2cfdec4a5ec925bbcb4093'),
}
for name,(url,sha) in assets.items():
    target=cache/name
    if not target.exists():
        with urllib.request.urlopen(url,timeout=120) as response:
            target.write_bytes(response.read())
    if hashlib.sha256(target.read_bytes()).hexdigest()!=sha:
        sys.exit("Invalid provider hash: "+name)
if "--fetch-only" in sys.argv: sys.exit(0)
with z.ZipFile('Sounds-5.2.0.jar','w',8) as f:
 for path in [cache/n for n in assets]:
  with z.ZipFile(path) as src:
   for name in src.namelist():
    if name.startswith(('lavalink-plugins/','META-INF/MANIFEST','java/')) or name in f.NameToInfo:continue
    f.writestr(name,src.read(name))
 for path in sorted(glob.glob(str(out/'**/*'),recursive=True)):
  if 'Check' not in path and Path(path).relative_to(out).as_posix().rstrip('/')+'/' not in f.NameToInfo:f.write(path,Path(path).relative_to(out).as_posix())
 f.write('lavalink-plugins/sounds.properties','lavalink-plugins/sounds.properties')
 f.write('sounds-defaults.properties')
 for name in ['SlugYZeon','LavaSrc','youtube-source']:
  f.write('notices/'+name+'.txt','META-INF/licenses/'+name+'.txt')
 f.writestr('META-INF/NOTICE','Sounds AIO bundle. Contains unmodified provider classes from xylen-py/SlugYZeon 4.4.7, topi314/LavaSrc 4.8.3, lavalink-devs/youtube-source f45bbb7aebfcbc1c553769e04af6cd43afa8b7c3. Original plugin descriptors replaced with a single Sounds Spring configuration.')
