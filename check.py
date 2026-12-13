"""Local node health report. No token written to the report."""
import os, json, getpass, sys, html, datetime, urllib.request, urllib.parse
from pathlib import Path
from urllib.error import HTTPError
base=os.getenv('LL_URL','http://127.0.0.1:2333').rstrip('/')
if not base.startswith(('https://','http://127.0.0.1:','http://localhost:')):
    sys.exit('Use HTTPS for a remote node.')
password=os.getenv('LL_PASSWORD') or getpass.getpass('Lavalink password: ')
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args):return None
opener=urllib.request.build_opener(NoRedirect)
def read(path):
    request=urllib.request.Request(base+'/v4/'+path,headers={'Authorization':password})
    with opener.open(request,timeout=25) as r:return json.load(r)
try:
    info=read('info')
    status=read('sounds/status')
    health=read("sounds/health")
except HTTPError as e:
    sys.exit('HTTP '+str(e.code)+' — check password, plugin and URL.')
except Exception as e:
    sys.exit('Cannot connect to node: '+str(e))
rows={'Lavalink':info['version']['semver'],'Sources':', '.join(info['sourceManagers']),
      'Plugins':', '.join(p['name']+' '+p['version'] for p in info['plugins']),**status,**health}
if '--live' in sys.argv:
    for tag in ['yt','ytm','itunes','sc','gaana','amazon','sp','apple','jio','pandora','deezer','tidal','qobuz','vk','yandex']:
        try:
            result=read('loadtracks?'+urllib.parse.urlencode({'identifier':'sounds:'+tag+':Kesariya Arijit Singh'}))
            kind=result['loadType']
            rows['Lookup / '+tag]=kind+(' · '+str(len(result['data']))+' hits' if kind=='search' else '')
        except Exception as e:rows['Lookup / '+tag]=type(e).__name__
for k,v in rows.items():print(k,v)
report='''<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Sounds · Node status</title><style>body{background:#10111a;color:#ebeefa;font:16px/1.55 system-ui;margin:6% auto;max-width:850px;padding:0 5%}h1{font-size:38px;margin:0}small{color:#9ae6da}main{background:#191d2a;border-radius:16px;padding:16px;margin-top:24px}section{border-bottom:1px solid #313748;padding:12px;display:grid;grid-template-columns:32% 68%;overflow-wrap:anywhere}b{color:#b7afff}section:last-child{border:none}</style>
<h1>Sounds / Node status</h1><small>Local snapshot · '''+datetime.datetime.now().isoformat(timespec='seconds')+'</small><main>'
for k,v in rows.items():report+='<section><b>'+html.escape(k)+'</b><span>'+html.escape(str(v))+'</span></section>'
Path('sounds-status.html').write_text(report+'</main><p>Source registration and search results do not verify voice playback.</p>',encoding='utf-8')
