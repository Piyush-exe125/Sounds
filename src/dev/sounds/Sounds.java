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
    final Routes routes=new Routes();
    final LongAdder redirects=new LongAdder();
    final LongAdder searches=new LongAdder(), misses=new LongAdder(), failures=new LongAdder(), hits=new LongAdder();
    final List<String> providers=Arrays.stream(System.getenv().getOrDefault("SOUNDS_PROVIDERS",
        "ytmsearch,ytsearch,scsearch").split(",")).map(String::trim)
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
    public AudioItem loadItem(AudioPlayerManager m, AudioReference ref){
        if(ref.identifier==null||!ref.identifier.startsWith("sounds:"))return null;
        String raw=ref.identifier.substring(7).strip();
        if(raw.isBlank()||raw.length()>240)return AudioReference.NO_TRACK;
        boolean apple=raw.startsWith("itunes:");
        String target=apple?null:routes.resolve(raw);
        if(target!=null){
            if(target.isEmpty())return AudioReference.NO_TRACK;
            redirects.increment();
            return new AudioReference(target,null);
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
        cache.put(raw,new Entry(System.nanoTime()+120_000_000_000L,best.makeClone()));
        return best;
    }
    // Resolved tracks keep the original provider's encoder and decoder.
    public boolean isTrackEncodable(AudioTrack t){return false;}
    public void encodeTrack(AudioTrack t,DataOutput out){throw new UnsupportedOperationException();}
    public AudioTrack decodeTrack(AudioTrackInfo info,DataInput in){return null;}
    public void shutdown(){cache.clear();}
}
