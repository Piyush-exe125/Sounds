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
    volatile AudioPlayerManager manager;
    final LongAdder formatErrors=new LongAdder();
    final LongAdder retries=new LongAdder(), loginFailures=new LongAdder(), playbackErrors=new LongAdder();
    final java.util.concurrent.ConcurrentHashMap<String,Long> until=new java.util.concurrent.ConcurrentHashMap<>();
    final java.util.concurrent.ConcurrentHashMap<String,Integer> consecutive=new java.util.concurrent.ConcurrentHashMap<>();
    final List<String> recovery=Arrays.stream(System.getenv().getOrDefault("SOUNDS_RECOVERY","gnsearch,scsearch,ytmsearch")
        .split(",")).map(String::trim).filter(engines::containsKey).distinct().limit(4).toList();
    static final Map<String,String> engines=Map.of("ytsearch","youtube","ytmsearch","youtube",
        "gnsearch","gaana","scsearch","soundcloud","jssearch","jiosaavn","dzsearch","deezer");
    static final Set<String> direct=Set.of("scsearch","ytsearch","ytmsearch","gnsearch","azsearch","spsearch","pdsearch",
        "jssearch","dzsearch","amsearch","tdsearch","qbsearch","ymsearch","vksearch");
    boolean cooling(String name){return until.getOrDefault(name,0L)>System.currentTimeMillis();}
    void failed(String name,boolean login){
        playbackErrors.increment();
        if(login)loginFailures.increment();
        if(login||consecutive.merge(name,1,Integer::sum)>=2){
            until.put(name,System.currentTimeMillis()+90000);
            consecutive.remove(name);
            cache.clear();
            Alerts.notifyCooldown(name,login);
        }
    }
    void success(String name){consecutive.remove(name);until.remove(name);}
    Map<String,Object> health(){
        Map<String,Long> cooldowns=new TreeMap<>();
        until.forEach((k,v)->{if(cooling(k))cooldowns.put(k,Math.max(0L,v-System.currentTimeMillis()));});
        return Map.of("formatErrors",formatErrors.sum(),"retries",retries.sum(),"loginErrors",loginFailures.sum(),"playbackErrors",playbackErrors.sum(),
            "cooldownMs",cooldowns,"order",recovery,"registered",manager==null?List.of():
              manager.getSourceManagers().stream().map(AudioSourceManager::getSourceName).toList());
    }
    AudioTrack protect(AudioTrack t){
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
        String engine=engines.get(prefix);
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
        return null;
    }
    InternalAudioTrack alternative(AudioTrackInfo wanted,Set<String> tried){
        String title=wanted.title.replaceAll("(?i)\\s*[(\\[](official|lyrics|audio|video)[^)\\]]*[)\\]]","").strip();
        if(words(title).isEmpty())return null;
        String query=title+" "+wanted.author.replaceAll("(?i) - topic$","");
        for(String prefix:recovery){
            String engine=engines.get(prefix);
            if(tried.contains(engine)||cooling(engine)||Thread.currentThread().isInterrupted())continue;
            var item=lookup(manager,prefix,query);
            if(item==null&&!query.equals(title)&&!Thread.currentThread().isInterrupted())item=lookup(manager,prefix,title);
            InternalAudioTrack best=null; int high=59;
            for(var candidate:tracks(item).stream().limit(12).toList()){
                if(!(candidate instanceof InternalAudioTrack t)||t instanceof Recovery||t.getInfo().isStream||
                    !engine.equals(t.getSourceManager().getSourceName()))continue;
                var i=t.getInfo();
                if(wanted.length>0&&i.length>0&&Math.abs(wanted.length-i.length)>15000)continue;
                if(score(title,i.title,"",0,0)<60)continue;
                int points=score(query,i.title,i.author,wanted.length/1000,i.length);
                if(points>high){best=t;high=points;}
            }
            if(best!=null)return best;
        }
        return null;
    }
    AudioItem routed(AudioPlayerManager m,String prefix,String query){
        if(query.isBlank()||query.length()>500)return AudioReference.NO_TRACK;
        String engine=engines.getOrDefault(prefix,prefix);
        boolean paused=cooling(engine);
        var item=paused?null:lookup(m,prefix,query);
        if(item==null&&engines.containsKey(prefix)){
            for(String alt:recovery){
                if(engines.get(alt).equals(engines.get(prefix))||cooling(engines.get(alt)))continue;
                item=lookup(m,alt,query);
                if(item!=null)break;
            }
        }
        if(item==null&&paused)item=lookup(m,prefix,query);
        return item==null?AudioReference.NO_TRACK:wrapResult(item);
    }
    final Routes routes=new Routes();
    final LongAdder redirects=new LongAdder();
    final LongAdder searches=new LongAdder(), misses=new LongAdder(), failures=new LongAdder(), hits=new LongAdder();
    final List<String> providers=Arrays.stream(System.getenv().getOrDefault("SOUNDS_PROVIDERS",
        "ytmsearch,gnsearch,scsearch").split(",")).map(String::trim)
        .filter(p->p.matches("[a-z0-9]{1,12}search")).distinct().limit(6).toList();
    record Entry(long expires, AudioTrack track){}
    private final Map<String,Entry> cache=Collections.synchronizedMap(new LinkedHashMap<>(){
        private static final long serialVersionUID=1L;
        protected boolean removeEldestEntry(Map.Entry<String,Entry> e){return size()>256;}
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
        if((ref.identifier.startsWith("https://")||ref.identifier.startsWith("http://"))&&youtubeUrl(ref.identifier)){
            for(var src:m.getSourceManagers()){
                if(src!=this&&"youtube".equals(src.getSourceName())){
                    redirects.increment();
                    var item=src.loadItem(m,ref);
                    return item==null?AudioReference.NO_TRACK:wrapResult(item);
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
        boolean apple=raw.startsWith("itunes:");
        String target=apple?null:routes.resolve(raw);
        if(target!=null){
            if(target.isEmpty())return AudioReference.NO_TRACK;
            redirects.increment();
            if(target.startsWith("https://"))return new AudioReference(target,null);
            int end=target.indexOf(':');
            return routed(m,target.substring(0,end),target.substring(end+1));
        }
        searches.increment();
        Entry old=cache.get(raw);
        if(old!=null&&old.expires()>System.nanoTime()){hits.increment();return old.track().makeClone();}
        String metadata=apple?AppleCatalog.search(raw.substring(7).strip()):raw;
        if(metadata==null){misses.increment();return AudioReference.NO_TRACK;}
        String[] fields=metadata.split("[|]",2);
        String q=fields[0].strip();
        if(words(q).isEmpty())return AudioReference.NO_TRACK;
        long seconds=fields.length==2&&fields[1].matches("[0-9]{1,5}")?Long.parseLong(fields[1]):0;
        AudioTrack best=null; int high=49;
        for(String p:providers){
            if(cooling(engines.getOrDefault(p,p)))continue;
            for(AudioSourceManager src:m.getSourceManagers()){
                if(src instanceof Sounds)continue;
                try{
                    AudioItem item=src.loadItem(m,new AudioReference(p+":"+q,null));
                    List<AudioTrack> tracks=item instanceof AudioPlaylist pl?pl.getTracks():
                        item instanceof AudioTrack tr?List.of(tr):List.of();
                    for(AudioTrack tr:tracks.stream().limit(15).toList()){
                        var info=tr.getInfo();
                        int value=score(q,info.title,info.author,seconds,tr.getDuration());
                        if(value>high){high=value;best=tr;}
                    }
                }catch(Exception ex){
                    if(Thread.currentThread().isInterrupted())return AudioReference.NO_TRACK;
                    failures.increment();
                }
            }
            if(high>=90)break;
        }
        if(best==null){misses.increment();return AudioReference.NO_TRACK;}
        best=protect(best);
        cache.put(raw,new Entry(System.nanoTime()+120_000_000_000L,best.makeClone()));
        return best;
    }
    public boolean isTrackEncodable(AudioTrack t){return t instanceof Recovery;}
    public void encodeTrack(AudioTrack t,DataOutput out)throws IOException{
        var track=((Recovery)t).primary;
        var source=track.getSourceManager();
        out.writeUTF(source.getSourceName());
        source.encodeTrack(track,out);
    }
    public AudioTrack decodeTrack(AudioTrackInfo info,DataInput in)throws IOException{
        String name=in.readUTF();
        if(name.equals("sounds")||manager==null)return null;
        for(var src:manager.getSourceManagers())if(name.equals(src.getSourceName())){
            var track=src.decodeTrack(info,in);
            return track instanceof InternalAudioTrack t?new Recovery(this,t):null;
        }
        return null;
    }
    public void shutdown(){cache.clear();}
}
