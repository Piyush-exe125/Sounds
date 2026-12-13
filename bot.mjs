// Node 20+, server-side only. Pass the identifier unchanged to your Lavalink client.
export function identifier(input) {
  const q=input.trim();
  if(!q) throw Error('Empty request');
  if(/^https:\/\//i.test(q))return q;
  if(/^(sounds|[a-z]{1,12}search):/.test(q))return q;
  if(/^(itunes|yt|myt|ytm|sc|gaana|amazon|sp|jio|apple|deezer|tidal|qobuz|pandora|catalog|yandex|vk):/i.test(q))return 'sounds:'+q;
  return 'sounds:'+q.replaceAll('|',' ');
}
export async function load(input){
  const base=new URL(process.env.LL_URL||'http://127.0.0.1:2333');
  if(!process.env.LL_PASSWORD)throw Error('LL_PASSWORD missing');
  if(base.protocol!=='https:'&&base.hostname!=='127.0.0.1')throw Error('Use HTTPS for remote nodes');
  const url=new URL('/v4/loadtracks',base);
  url.searchParams.set('identifier',identifier(input));
  const res=await fetch(url,{headers:{Authorization:process.env.LL_PASSWORD},redirect:'error',signal:AbortSignal.timeout(30000)});
  if(!res.ok)throw Error('Lavalink '+res.status);
  const {loadType,data}=await res.json();
  if(loadType==='error')throw Error(data.message);
  return loadType==='track'?[data]:loadType==='playlist'?data.tracks:loadType==='search'?data.slice(0,1):[];
}
