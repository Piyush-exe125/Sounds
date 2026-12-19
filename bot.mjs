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

// Preload one queued item near the end of the current song. Reuse its result.
export function nextTrack() {
  let pending
  return {
    warm(input) {
      if (pending?.input !== input || pending.expires <= Date.now()) {
        pending = {input, expires: Date.now()+45000, result: load(input).catch(()=>[])}
      }
      return pending.result
    },
    async take(input) {
      const tracks = await this.warm(input)
      if (pending?.input === input) pending = undefined
      return tracks.length ? tracks : load(input)
    },
    clear() { pending = undefined }
  }
}

async function sounds(endpoint,params={}) {
  const base = new URL(process.env.LL_URL||'http://127.0.0.1:2333')
  if (!process.env.LL_PASSWORD || (base.protocol!=='https:' && base.hostname!=='127.0.0.1')) throw Error('Check private node settings')
  const url = new URL('/v4/sounds/'+endpoint,base)
  url.search = new URLSearchParams(params)
  const response = await fetch(url,{headers:{Authorization:process.env.LL_PASSWORD},redirect:'error',signal:AbortSignal.timeout(10000)})
  if (!response.ok) throw Error('Sounds '+response.status)
  return response.json()
}
export async function preset(name,current={}) {
  const list=await sounds('filters')
  if (!Object.hasOwn(list,name)) throw Error('Unknown preset')
  // The caller supplies current filters when merging only a dynamics mode.
  if (['balanced','night','limit','room','studio','cinema','basspro'].includes(name))
    return {...current,pluginFilters:{...current.pluginFilters,...list[name].pluginFilters}}
  return list[name]
}
export async function autoplay(artist,title,recent=[]) {
  const {queries=[]}=await sounds('radio',{artist,exclude:title})
  const used=new Set([title,...recent].filter(Boolean).map(t=>t.toLowerCase()))
  for(const query of queries.slice(0,4)){
    const [track]=await load(query)
    if(track && !used.has(track.info.title.toLowerCase()))return track
  }
  return null
}
export const lyrics=(artist,title)=>sounds('lyrics',{artist,title})
export const stations=name=>sounds('stations',{name})
export const podcasts=name=>sounds('podcasts',{name})

export const quality = () => sounds('quality')

// Lavalink accepts out-of-range filter values on PATCH and only fails later, while the track starts.
// The track then dies with a confusing "Something went wrong when decoding the track" error.
// Run every filters object through this before sending it. Invalid effects are dropped with a warning.
export function sanitizeFilters(filters = {}) {
  const out = {...filters}
  const num = v => (v === undefined || v === null ? undefined : Number(v))
  const inRange = (v, min, max, includeMin = false) =>
    v === undefined || (Number.isFinite(v) && (includeMin ? v >= min : v > min) && v <= max)
  const drop = (name, why) => { console.warn(`[sounds] dropped invalid ${name} filter: ${why}`); delete out[name] }
  for (const [name, maxFrequency] of [['tremolo', Infinity], ['vibrato', 14]]) {
    const f = out[name]
    if (f === undefined) continue
    if (f === null || typeof f !== 'object') { delete out[name]; continue }
    if (!inRange(num(f.frequency), 0, maxFrequency)) drop(name, 'frequency must be > 0' + (maxFrequency < Infinity ? ` and <= ${maxFrequency}` : ''))
    else if (!inRange(num(f.depth), 0, 1)) drop(name, 'depth must be > 0 and <= 1')
  }
  const t = out.timescale
  if (t && typeof t === 'object') {
    for (const key of ['speed', 'pitch', 'rate']) {
      if (!inRange(num(t[key]), 0, Infinity)) { drop('timescale', `${key} must be > 0`); break }
    }
  }
  return out
}

// Call after a player exists. Use the same Lavalink node and session as the bot.
export async function applyQuality(sessionId, guildId, mode) {
  if (!/^[a-zA-Z0-9_-]{1,128}$/.test(sessionId) || !/^[0-9]{1,20}$/.test(guildId)) throw Error('Invalid player IDs')
  const filters = mode ? await preset(mode.toLowerCase().replaceAll(' ','')) : (await quality()).filters
  const url = new URL('/v4/sessions/'+sessionId+'/players/'+guildId,process.env.LL_URL||'http://127.0.0.1:2333')
  if (!process.env.LL_PASSWORD || (url.protocol!=='https:' && url.hostname!=='127.0.0.1')) throw Error('Check private node settings')
  const response = await fetch(url,{method:'PATCH',redirect:'error',signal:AbortSignal.timeout(8000),
    headers:{Authorization:process.env.LL_PASSWORD,'Content-Type':'application/json'},body:JSON.stringify({volume:100,filters:sanitizeFilters(filters)})})
  if (!response.ok) throw Error('Quality update failed '+response.status)
  return (await response.json()).filters
}

// Node-side helper for the 20 fixed center frequencies listed by /v4/sounds/quality.
export function eq20(gains) {
  if (!Array.isArray(gains) || gains.length!==20 || !gains.every(v=>Number.isFinite(v)&&Math.abs(v)<=9))
    throw RangeError('Expected 20 gains from -9 to +9 dB')
  return {pluginFilters:{sounds:{mode:'eq20',gains:[...gains]}}}
}
