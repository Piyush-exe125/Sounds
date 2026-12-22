package dev.sounds;
import com.sedmelluq.discord.lavaplayer.track.*;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import java.io.IOException;
import java.net.URI;
import java.util.*;

final class Mirror extends DelegatedAudioTrack {
    static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(Mirror.class);
    static final String CODEC="sounds-mirror-v1";
    static final Set<String> CATALOGS=Set.of("spotify","amazonmusic","applemusic");
    final Sounds core;
    final String catalog;
    Mirror(Sounds core,String catalog,AudioTrackInfo info){
        super(info);
        this.core=core;
        this.catalog=catalog;
    }
    public AudioSourceManager getSourceManager(){return core;}
    protected AudioTrack makeShallowClone(){return new Mirror(core,catalog,getInfo());}
    static String host(String link){
        try{
            URI uri=URI.create(link);
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||
                uri.getUserInfo()!=null||uri.getPort()!=-1)return "";
            String host=uri.getHost().toLowerCase(Locale.ROOT);
            if(host.equals("music.apple.com"))return "applemusic";
            if(host.equals("open.spotify.com")||host.equals("spotify.link")||host.equals("spotify.app.link"))return "spotify";
            if(host.matches("music[.]amazon[.](com|in|co[.]uk|de|fr|es|it|ca|co[.]jp|com[.]au|com[.]br|com[.]mx)"))return "amazonmusic";
        }catch(IllegalArgumentException ignored){}
        return "";
    }
    static String clean(String title){
        String text=title.replaceAll("(?i)\\s*[(\\[](from |official|lyrics|audio|video)[^)\\]]*[)\\]]","").strip();
        return text;
    }
    static String query(AudioTrackInfo info){
        return (clean(info.title)+" "+Objects.toString(info.author,"").split("[,&]",-1)[0]).strip();
    }
    static boolean validIsrc(String value){
        return value!=null&&value.matches("[A-Za-z]{2}[A-Za-z0-9]{3}[0-9]{7}");
    }
    static boolean preview(AudioTrackInfo want,AudioTrackInfo got){
        return got.length>0&&got.length<=31000&&(want.length<=0||want.length>46000)||
            (Sounds.words(got.title).contains("preview")&&!Sounds.words(want.title).contains("preview"));
    }
    static int rank(AudioTrackInfo want,AudioTrackInfo got){
        if(got.isStream||got.title==null||got.title.isBlank())return -1;
        if(preview(want,got))return -1;
        if(want.length>0&&got.length>0&&Math.abs(want.length-got.length)>15000)return -1;
        if(validIsrc(want.isrc)&&validIsrc(got.isrc))return want.isrc.equalsIgnoreCase(got.isrc)?200:-1;
        String title=clean(want.title);
        if(Sounds.words(title).isEmpty()||Sounds.score(title,got.title,"",0,0)<60)return -1;
        var variants=Set.of("remix","cover","slowed","instrumental","karaoke","nightcore","live","sped","lofi","reverb");
        var actual=Sounds.words(got.title);
        actual.retainAll(variants);
        actual.removeAll(Sounds.words(want.title));
        if(!actual.isEmpty())return -1;
        String artist=Objects.toString(want.author,"");
        var artists=Sounds.words(artist);
        artists.removeAll(Set.of("and","feat","ft","the","unknown","artist"));
        if(!artists.isEmpty()&&Collections.disjoint(artists,Sounds.words(got.title+" "+got.author)))return -1;
        int score=Sounds.score(title+" "+artist,got.title,got.author,want.length/1000,got.length);
        if(artist.contains(",")||artist.contains("&")){
            for(String part:artist.split("[,&]")){
                if(!Collections.disjoint(Sounds.words(part),Sounds.words(got.title+" "+got.author)))
                    score=Math.max(score,Sounds.score(title+" "+part,got.title,got.author,want.length/1000,got.length));
            }
        }
        return score;
    }
    private record Pick(InternalAudioTrack track,int score){}
    private Pick find(String prefix,String q){
        Pick best=null;
        var results=core.lookup(core.manager,prefix,q);
        for(var track:Sounds.tracks(results).stream().limit(12).toList()){
            if(!(track instanceof InternalAudioTrack t)||t instanceof Recovery||t instanceof Mirror||
                t.getSourceManager()==null||!Sounds.engines.get(prefix).equals(t.getSourceManager().getSourceName()))continue;
            if(core.stability.strict&&t.getInfo().title!=null&&Stability.variant(getInfo().title,t.getInfo().title))continue;
            int value=rank(getInfo(),t.getInfo());
            if(value<60)continue;
            int adjusted=Math.max(60,core.qualityRank(prefix,getInfo().title,t.getInfo(),value));
            if(best==null||adjusted>best.score())best=new Pick(t,adjusted);
        }
        return best;
    }
    static final List<String> ORDER=List.of("ytsearch","ytmsearch","gnsearch","scsearch");
    InternalAudioTrack resolve(){
        if(catalog.equals("youtube-public"))return null; // Legacy queued metadata cannot substitute audio.
        var info=getInfo();
        String query=query(info);
        var options=new ArrayList<String>();
        boolean jio=catalog.equals("jiosaavn");
        for(String prefix:jio?List.of("gnsearch","scsearch","ytmsearch","ytsearch"):ORDER){
            String engine=Sounds.engines.get(prefix);
            if(!core.cooling(engine))options.add(prefix);
        }
        if(!jio&&!core.cooling("jiosaavn")&&core.manager.getSourceManagers().stream().anyMatch(src->"jiosaavn".equals(src.getSourceName())))options.add("jssearch");
        if(options.contains("ytmsearch")){
            if(!query.equals(clean(info.title)))options.add("short");
            if(validIsrc(info.isrc))options.add(jio?options.size():0,"isrc");
        }
        Pick p=core.fast.first(options,100,key->key.equals("isrc")?find("ytsearch",info.isrc):
            key.equals("short")?find("ytmsearch",clean(info.title)):find(key,query),Pick::score,90,core.stability.budget);
        if(p!=null){
            if("youtube".equals(p.track().getSourceManager().getSourceName()))core.youtubeMatches.increment();
            else core.catalogFallbacks.increment();
            return p.track();
        }
        if(Thread.currentThread().isInterrupted())return null;
        var alternate=core.alternative(info,Set.of("youtube"),true);
        if(alternate!=null&&rank(info,alternate.getInfo())>=60){core.catalogFallbacks.increment();return alternate;}
        core.catalogMisses.increment();
        return null;
    }
    public void process(LocalAudioTrackExecutor executor)throws Exception{
        var selected=resolve();
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        if(selected==null)throw new IOException("No matching playable recording for "+catalog+" track");
        log.info("Mirror {} {} matched {} {}",catalog,getIdentifier(),selected.getSourceManager().getSourceName(),selected.getIdentifier());
        var player=new Recovery(core,selected,getInfo());
        player.setUserData(getUserData());
        java.util.concurrent.CompletableFuture.delayedExecutor(5,java.util.concurrent.TimeUnit.SECONDS)
            .execute(()->{if(executor.getAudioBuffer().hasReceivedFrames())core.started.increment();
                log.info("Mirror output catalog={} frames={} positionMs={}",catalog,
                executor.getAudioBuffer().hasReceivedFrames(),executor.getPosition());});
        processDelegate(player,executor);
    }
}
