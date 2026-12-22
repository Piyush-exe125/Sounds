package dev.sounds;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.*;
import org.springframework.stereotype.Component;
import java.util.*;
import java.io.*;
import java.util.concurrent.atomic.LongAdder;

@Component
public class Sounds implements AudioSourceManager {
    final Map<String,LongAdder> attempts=new java.util.concurrent.ConcurrentHashMap<>();
    final Map<String,LongAdder> errors=new java.util.concurrent.ConcurrentHashMap<>();
    final Engine engine=new Engine();
    final Stability stability=new Stability();
    boolean publicMetadata=true,instagram=true;
    final LongAdder publicMatches=new LongAdder(),mixSeeds=new LongAdder();
    final LongAdder videoRetries=new LongAdder(),videoMatches=new LongAdder();
    final LongAdder started=new LongAdder();
    final Master.Metrics metrics=new Master.Metrics();
    final Meter.Stats meter=new Meter.Stats();
    boolean monitoring=true,autoRecovery=true,midTrackRecovery=true,healthCheck=true;
    String mode="ultra";
    final FastLookup fast=new FastLookup();
    final LongAdder textFallbacks=new LongAdder(),youtubeMatches=new LongAdder(),catalogFallbacks=new LongAdder(),catalogMisses=new LongAdder();
    static final Map<String,String> catalogs=Map.of("spsearch","spotify","azsearch","amazonmusic","amsearch","applemusic");
    volatile AudioPlayerManager manager;
    final LongAdder formatErrors=new LongAdder();
    final LongAdder retries=new LongAdder(), loginFailures=new LongAdder(), playbackErrors=new LongAdder();
    final java.util.concurrent.ConcurrentHashMap<String,Long> until=new java.util.concurrent.ConcurrentHashMap<>();
    final java.util.concurrent.ConcurrentHashMap<String,Integer> consecutive=new java.util.concurrent.ConcurrentHashMap<>();
    final List<String> recovery=Arrays.stream(System.getenv().getOrDefault("SOUNDS_RECOVERY","gnsearch,scsearch,jssearch,ytmsearch")
        .split(",")).map(String::trim).filter(engines::containsKey).distinct().limit(4).toList();
    static final Map<String,String> engines=Map.of("ytsearch","youtube","ytmsearch","youtube",
        "gnsearch","gaana","scsearch","soundcloud","jssearch","jiosaavn","dzsearch","deezer");
    static final Set<String> direct=Set.of("scsearch","ytsearch","ytmsearch","gnsearch","azsearch","spsearch","pdsearch",
        "jssearch","dzsearch","amsearch","tdsearch","qbsearch","ymsearch","vksearch");
    int qualityRank(String prefix,String query,AudioTrackInfo got,int base){
        if(!(mode.equals("ultra")||mode.equals("ultrapro"))||base<50)return base;
        var title=words(got.title);
        var requested=words(query);
        int bonus=0;
        if(title.contains("official")||Objects.toString(got.author,"").endsWith(" - Topic"))bonus=5;
        if(got.isrc!=null&&!got.isrc.isBlank())bonus+=2;
        for(String tag:List.of("sped","nightcore","reverb","karaoke","remix","slowed","cover","instrumental","lofi","live"))
            if(title.contains(tag)&&!requested.contains(tag))return base-35;
        if(mode.equals("ultrapro")){
            for(String tag:List.of("reupload","lowquality","demo","preview","snippet","bootleg","reaction","teaser"))
                if(title.contains(tag)&&!requested.contains(tag))return base-50;
            if(title.contains("audio")&&title.contains("official"))bonus+=6;
            if(got.isStream&&!requested.contains("live"))bonus-=25;
        }
        return base+bonus-meter.penalty(engines.getOrDefault(prefix,prefix));
    }
    boolean cooling(String name){return healthCheck&&until.getOrDefault(name,0L)>System.currentTimeMillis();}
    private final Map<String,Long> blockedVideos=Collections.synchronizedMap(new LinkedHashMap<String,Long>(){
        private static final long serialVersionUID=1L;
        protected boolean removeEldestEntry(Map.Entry<String,Long> e){return size()>512;}
    });
    boolean coolingTrack(String name,String id){
        return cooling(name)||(healthCheck&&"youtube".equals(name)&&blockedVideos.getOrDefault(id,0L)>System.currentTimeMillis());
    }
    // Login errors on several different videos within a minute mean YouTube is rejecting this IP, not one age-gated video.
    private static final int IP_FLAG_VIDEOS=3;
    private static final long IP_FLAG_WINDOW_MS=60_000;
    private final Map<String,Long> recentLogin=new LinkedHashMap<>();
    final LongAdder youtubeIpFlags=new LongAdder();
    private boolean youtubeIpFlagged(String id,long now){
        synchronized(recentLogin){
            recentLogin.put(String.valueOf(id),now);
            recentLogin.values().removeIf(seen->now-seen>IP_FLAG_WINDOW_MS);
            if(recentLogin.size()<IP_FLAG_VIDEOS)return false;
            recentLogin.clear();
            return true;
        }
    }
    void failed(String name,boolean login,String id){
        errors.computeIfAbsent(name,k->new LongAdder()).increment();
        playbackErrors.increment();
        if(login)loginFailures.increment();
        if(!healthCheck)return;
        if(login&&"youtube".equals(name)){
            long now=System.currentTimeMillis();
            blockedVideos.put(id,now+stability.cooldown*1000L);
            if(youtubeIpFlagged(id,now)){
                int seconds=Math.max(180,stability.cooldown*2);
                until.put("youtube",now+seconds*1000L);
                youtubeIpFlags.increment();
                cache.clear();fast.invalidate("youtube");
                Mirror.log.warn("Sounds YouTube rejected {} different videos with login errors in {}s. Treating it as an IP or session block for {}s; "+
                    "explicit YouTube requests remain YouTube-only. Check youtube oauth, poToken/visitorData or proxy settings.",IP_FLAG_VIDEOS,IP_FLAG_WINDOW_MS/1000,seconds);
            }
            return;
        }
        if(login||consecutive.merge(name,1,Integer::sum)>=2){
            until.put(name,System.currentTimeMillis()+stability.cooldown*1000L);
            consecutive.remove(name);
            cache.clear();fast.invalidate(name);
        }
    }
    void success(String name,String id){
        if("youtube".equals(name))blockedVideos.remove(id);
        consecutive.remove(name);until.remove(name);}
    Map<String,Object> health(){
        Map<String,Long> cooldowns=new TreeMap<>();
        until.forEach((k,v)->{if(cooling(k))cooldowns.put(k,Math.max(0L,v-System.currentTimeMillis()));});
        int videoCount;
        synchronized(blockedVideos){
            long now=System.currentTimeMillis();
            blockedVideos.values().removeIf(expiry->expiry<=now);
            videoCount=blockedVideos.size();
        }
        return Map.of("videoCooldowns",videoCount,"formatErrors",formatErrors.sum(),"retries",retries.sum(),"loginErrors",loginFailures.sum(),"youtubeIpFlags",youtubeIpFlags.sum(),"playbackErrors",playbackErrors.sum(),
            "cooldownMs",cooldowns,"order",recovery,"registered",manager==null?List.of():
              manager.getSourceManagers().stream().map(AudioSourceManager::getSourceName).toList());
    }
    AudioTrack protect(AudioTrack t){
        if(t instanceof Mirror||t instanceof Recovery)return t;
        if(t.getSourceManager()!=null&&Mirror.CATALOGS.contains(t.getSourceManager().getSourceName())&&!t.getInfo().isStream)
            return new Mirror(this,t.getSourceManager().getSourceName(),t.getInfo());
        if(t instanceof InternalAudioTrack track&&!(track instanceof Recovery)&&!t.getInfo().isStream&&
           t.getSourceManager()!=null&&t.getSourceManager().isTrackEncodable(t))return new Recovery(this,track);
        return t;
    }
    static List<AudioTrack> tracks(AudioItem item){
        return item instanceof AudioPlaylist p?p.getTracks():item instanceof AudioTrack t?List.of(t):List.of();
    }
    static boolean unsupported(Throwable e){
        for(int i=0;i<12&&e!=null;i++,e=e.getCause())
            if(String.valueOf(e.getMessage()).contains("Did not detect any supported formats"))return true;
        return false;
    }
    AudioItem lookup(AudioPlayerManager m,String prefix,String q){
        String engine=catalogs.getOrDefault(prefix,engines.getOrDefault(prefix,"other"));
        return fast.cached(prefix+":"+q,()->stability.lookup(engine,()->fetch(m,prefix,q)));
    }
    private AudioItem fetch(AudioPlayerManager m,String prefix,String q){
        String engine=catalogs.getOrDefault(prefix,engines.get(prefix));
        for(var src:m.getSourceManagers()){
            if(Thread.currentThread().isInterrupted())return null;
            if(src==this||engine!=null&&!engine.equals(src.getSourceName()))continue;
            try{
                var result=src.loadItem(m,new AudioReference(prefix+":"+q,null));
                if(!tracks(result).isEmpty())return result;
            }catch(Exception ex){
                if(Recovery.cancelled(ex)){Thread.currentThread().interrupt();return null;}
                failures.increment();
                if("scsearch".equals(prefix)&&unsupported(ex)){
                    formatErrors.increment();
                    for(int offset=0;offset<3;offset++){
                        try{
                            var page=src.loadItem(m,new AudioReference("scsearch["+offset+",1]:"+q,null));
                            if(!tracks(page).isEmpty())return page;
                        }catch(Exception single){
                            if(Recovery.cancelled(single)){Thread.currentThread().interrupt();return null;}
                            if(!unsupported(single))break;
                        }
                    }
                }
            }
        }
        if("amsearch".equals(prefix))
            return AppleCatalog.load(this,"search?country=IN&entity=song&limit=12&term="+java.net.URLEncoder.encode(q,java.nio.charset.StandardCharsets.UTF_8));
        return null;
    }
    AudioItem catalogUrl(AudioPlayerManager m,String catalog,AudioReference ref){
        if("amazonmusic".equals(catalog)){
            var key=AmazonCatalog.key(ref.identifier);
            if(key!=null){
                var item=fast.cached("amazon:"+key.host()+":"+key.id(),()->AmazonCatalog.load(this,key));
                if(item!=null)return item;
                Mirror.log.warn("Amazon track metadata missing for {}",key.id());
            }
        }
        for(var src:m.getSourceManagers()){
            if(!catalog.equals(src.getSourceName()))continue;
            try{
                var item=src.loadItem(m,ref);
                if(item!=null&&item!=AudioReference.NO_TRACK)return wrapResult(item);
            }catch(RuntimeException e){
                if(Recovery.cancelled(e)){Thread.currentThread().interrupt();return AudioReference.NO_TRACK;}
                failures.increment();
            }
        }
        if("applemusic".equals(catalog)){
            String path=AppleCatalog.lookupPath(ref.identifier);
            if(path!=null){
                var item=fast.cached("apple:"+path,()->AppleCatalog.load(this,path));
                if(item!=null)return item;
            }
        }
        return AudioReference.NO_TRACK;
    }
    InternalAudioTrack alternative(AudioTrackInfo wanted,Set<String> tried){
        return alternative(wanted,tried,false);
    }
    InternalAudioTrack alternative(AudioTrackInfo wanted,Set<String> tried,boolean mirror){
        return Backup.select(this,wanted,tried,mirror,false);
    }
    AudioItem routed(AudioPlayerManager m,String prefix,String query){
        if(query.isBlank()||query.length()>500)return AudioReference.NO_TRACK;
        String engine=engines.getOrDefault(prefix,prefix);
        boolean paused=cooling(engine);
        var order=new LinkedHashSet<String>();
        if(!paused)order.add(prefix);
        if(engines.containsKey(prefix)&&!"youtube".equals(engine)){
            for(String alt:recovery)
                if(!engines.get(alt).equals(engine)&&!cooling(engines.get(alt)))order.add(alt);
        }
        if(prefix.equals("jssearch")&&m.getSourceManagers().stream().noneMatch(src->"jiosaavn".equals(src.getSourceName()))){
            textFallbacks.increment();
            order.clear();
            for(String p:List.of("gnsearch","scsearch","ytmsearch","ytsearch")){
                String source=engines.get(p);
                if(!cooling(source)&&m.getSourceManagers().stream().anyMatch(src->source.equals(src.getSourceName())))
                    order.add(p);
            }
            paused=false;
        }
        if(paused)order.add(prefix);
        var item=fast.first(List.copyOf(order),180,p->lookup(m,p,query),t->1,1);
        if(item==null&&catalogs.containsKey(prefix)&&!query.contains("://")&&!Thread.currentThread().isInterrupted()){
            textFallbacks.increment();
            return routed(m,"ytsearch",query);
        }
        return item==null?AudioReference.NO_TRACK:wrapResult(item);
    }
    final Routes routes=new Routes();
    final LongAdder redirects=new LongAdder();
    final LongAdder searches=new LongAdder(), misses=new LongAdder(), failures=new LongAdder(), hits=new LongAdder();
    final List<String> providers=Arrays.stream(System.getenv().getOrDefault("SOUNDS_PROVIDERS",
        "ytmsearch,ytsearch,gnsearch,scsearch,jssearch").split(",")).map(String::trim)
        .filter(p->p.matches("[a-z0-9]{1,12}search")).distinct().limit(6).toList();
    record Entry(long expires, AudioTrack track){}
    private final Map<String,Entry> cache=Collections.synchronizedMap(new LinkedHashMap<>(){
        private static final long serialVersionUID=1L;
        @Override protected boolean removeEldestEntry(Map.Entry<String,Sounds.Entry> e){return size()>Math.min(256,fast.maxEntries);}
    });
    public String getSourceName(){return "sounds";}
    static Set<String> words(String s){
        var result=new HashSet<>(Arrays.asList(s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}]+")));
        result.remove("");return result;
    }
    static int score(String query,String title,String artist,long expected,long length){
        var q=words(query); var t=words(title+" "+artist);
        int points=0;
        for(String w:q)if(t.contains(w))points++;
        points=100*points/Math.max(1,q.size());
        for(String w:List.of("cover","live","karaoke","remix","slowed","reverb","sped","acoustic"))
            if(t.contains(w)&&!q.contains(w))points-=30;
        if(expected>0 && length>0){
            long delta=Math.abs(length/1000-expected);
            points+=delta<=2?15:delta>12?-45:0;
        }
        return points;
    }
    static boolean youtubeUrl(String identifier){
        try{
            var uri=java.net.URI.create(identifier);
            if(!"https".equalsIgnoreCase(uri.getScheme())&&!"http".equalsIgnoreCase(uri.getScheme()))return false;
            if(uri.getHost()==null||uri.getUserInfo()!=null||uri.getPort()!=-1)return false;
            return switch(uri.getHost().toLowerCase(Locale.ROOT)){
                case "youtube.com","www.youtube.com","music.youtube.com","m.youtube.com","youtu.be" -> true;
                default -> false;
            };
        }catch(IllegalArgumentException e){return false;}
    }
    AudioItem wrapResult(AudioItem item){
        if(item instanceof AudioTrack t)return protect(t);
        if(!(item instanceof AudioPlaylist list))return item;
        var saved=list.getSelectedTrack();
        var result=new ArrayList<AudioTrack>();
        AudioTrack selected=null;
        for(AudioTrack track:list.getTracks()){
            AudioTrack wrapped=protect(track);
            result.add(wrapped);
            if(track==saved)selected=wrapped;
        }
        if(saved!=null&&selected==null)selected=protect(saved);
        return new BasicAudioPlaylist(list.getName(),result,selected,list.isSearchResult());
    }
    public AudioItem loadItem(AudioPlayerManager m, AudioReference ref){
        if(ref.identifier==null)return null;
        String ig=instagram?Instagram.page(ref.identifier):null;
        if(ig!=null){var item=Instagram.load(this,ig);return item==null?AudioReference.NO_TRACK:item;}
        if(ref.identifier.startsWith("https://")){
            var song=publicMetadata?PublicCatalog.key(ref.identifier):null;
            if(song!=null){
                if(song.catalog().equals("jiosaavn")&&m.getSourceManagers().stream().anyMatch(src->"jiosaavn".equals(src.getSourceName()))){
                    var nativeItem=catalogUrl(m,"jiosaavn",ref);
                    if(nativeItem!=AudioReference.NO_TRACK)return nativeItem;
                }
                var item=PublicCatalog.load(this,song);
                return item==null?AudioReference.NO_TRACK:item;
            }
            String catalog=Mirror.host(ref.identifier);
            if(!catalog.isEmpty())return catalogUrl(m,catalog,ref);
        }
        if((ref.identifier.startsWith("https://")||ref.identifier.startsWith("http://"))&&youtubeUrl(ref.identifier)){
            for(var src:m.getSourceManagers()){
                if(src!=this&&"youtube".equals(src.getSourceName())){
                    redirects.increment();
                    return VideoLookup.load(this,m,ref,src);
                }
            }
            return null;
        }
        int split=ref.identifier.indexOf(':');
        if(split<1)return null;
        String prefix=ref.identifier.substring(0,split);
        if(direct.contains(prefix)){
            redirects.increment();
            return routed(m,prefix,ref.identifier.substring(split+1));
        }
        if(!prefix.equals("sounds"))return null;
        String raw=ref.identifier.substring(7).strip();
        if(raw.isBlank()||raw.length()>240)return AudioReference.NO_TRACK;
        if(raw.startsWith("itunes:"))return routed(m,"amsearch",raw.substring(7));
        String target=routes.resolve(raw);
        if(target!=null){
            if(target.isEmpty())return AudioReference.NO_TRACK;
            redirects.increment();
            if(target.startsWith("https://"))return new AudioReference(target,null);
            int end=target.indexOf(':');
            return routed(m,target.substring(0,end),target.substring(end+1));
        }
        searches.increment();
        Entry old=fast.enabled?cache.get(raw):null;
        if(old!=null&&old.expires()>System.nanoTime()){hits.increment();return old.track().makeClone();}
        String metadata=raw;
        String[] fields=metadata.split("[|]",2);
        String q=fields[0].strip();
        if(words(q).isEmpty())return AudioReference.NO_TRACK;
        long seconds=fields.length==2&&fields[1].matches("[0-9]{1,5}")?Long.parseLong(fields[1]):0;
        record Match(AudioTrack track,int rank){}
        var order=providers.stream().filter(p->!cooling(engines.getOrDefault(p,p))).toList();
        // A cooldown should reorder providers, never turn every search into "no results".
        if(order.isEmpty())order=providers;
        Match match=fast.first(order,150,p->{
            Match top=null;
            for(var tr:tracks(lookup(m,p,q)).stream().limit(15).toList()){
                var info=tr.getInfo();
                int value=qualityRank(p,q,info,score(q,info.title,info.author,seconds,tr.getDuration()));
                if(value>=50&&(top==null||value>top.rank()))top=new Match(tr,value);
            }
            return top;
        },Match::rank,90);
        AudioTrack best=match==null?null:match.track();
        if(best==null){misses.increment();return AudioReference.NO_TRACK;}
        best=protect(best);
        if(fast.enabled)cache.put(raw,new Entry(System.nanoTime()+fast.trackTTL*1_000_000_000L,best.makeClone()));
        return best;
    }
    public boolean isTrackEncodable(AudioTrack t){return t instanceof Instagram||t instanceof Recovery||t instanceof Mirror;}
    public void encodeTrack(AudioTrack t,DataOutput out)throws IOException{
        if(t instanceof Instagram){out.writeUTF(Instagram.CODEC);return;}
        if(t instanceof Mirror mirror){
            out.writeUTF(Mirror.CODEC);
            out.writeUTF(mirror.catalog);
            return;
        }
        var track=((Recovery)t).primary;
        var source=track.getSourceManager();
        out.writeUTF(source.getSourceName());
        source.encodeTrack(track,out);
    }
    public AudioTrack decodeTrack(AudioTrackInfo info,DataInput in)throws IOException{
        String name=in.readUTF();
        if(name.equals(Instagram.CODEC))return instagram&&Instagram.page(info.uri)!=null?new Instagram(this,info):null;
        if(name.equals(Mirror.CODEC)){
            String catalog=in.readUTF();
            return (Mirror.CATALOGS.contains(catalog)||PublicCatalog.NAMES.contains(catalog))?new Mirror(this,catalog,info):null;
        }
        if(name.equals("sounds")||manager==null)return null;
        for(var src:manager.getSourceManagers())if(name.equals(src.getSourceName())){
            var track=src.decodeTrack(info,in);
            return track instanceof InternalAudioTrack t?new Recovery(this,t):null;
        }
        return null;
    }
    public void shutdown(){cache.clear();fast.close();engine.close();}
}
