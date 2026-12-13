package dev.sounds;
import com.sedmelluq.discord.lavaplayer.player.*;
import com.sedmelluq.discord.lavaplayer.track.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class CheckMirror {
    static class Provider extends CheckPlayback.Fake {
        final List<String> requests=new ArrayList<>();
        Provider(String name){super(name);}
        public AudioItem loadItem(AudioPlayerManager m,AudioReference ref){
            requests.add(ref.identifier);
            if(ref.identifier.equals("spsearch:Missing"))return null;
            if(ref.identifier.startsWith("https:")){
                SongPair pair=new SongPair(this);
                return new BasicAudioPlaylist("Album",List.of(pair.a,pair.b),pair.b,false);
            }
            return super.loadItem(m,ref);
        }
        static class SongPair {
            final AudioTrack a,b;
            SongPair(Provider p){a=new CheckPlayback.Song(p);b=new CheckPlayback.Song(p);}
        }
    }
    static void test()throws Exception{
        var m=new DefaultAudioPlayerManager();
        var core=new Sounds();
        var yt=new Provider("youtube");
        try{
            new Bind(core).configure(m);
            m.registerSourceManager(core);
            for(String name:List.of("spotify","amazonmusic","applemusic","gaana","soundcloud"))m.registerSourceManager(new Provider(name));
            m.registerSourceManager(yt);
            for(String p:List.of("spsearch:","amsearch:","azsearch:","sounds:sp:","sounds:apple:","sounds:amazon:")){
                var list=(AudioPlaylist)m.loadItemSync(p+"Khat");
                if(!(list.getTracks().get(0) instanceof Mirror)||!list.isSearchResult())throw new AssertionError(p);
            }
            for(String host:List.of("open.spotify.com","music.amazon.in","music.apple.com")){
                var list=(AudioPlaylist)m.loadItemSync("https://"+host+"/album/123");
                if(list.isSearchResult()||list.getSelectedTrack()!=list.getTracks().get(1)||
                    !list.getTracks().stream().allMatch(t->t instanceof Mirror))throw new AssertionError(host);
            }
            if(!yt.requests.isEmpty())throw new AssertionError("Eager resolution");
            String path=AppleCatalog.lookupPath("https://music.apple.com/in/album/test/123?i=456");
            if(!"lookup?country=IN&id=456".equals(path)||!Mirror.host("https://music.apple.com.example.org/in/album/123").isEmpty())
                throw new AssertionError();
            String body="""
                {"results":[{"kind":"song","artistName":"Singer","trackName":"Khat","trackId":456,"trackTimeMillis":240000}]}
                """;
            var t=(Mirror)AppleCatalog.parse(core,path,body);
            var decoded=(Mirror)m.decodeTrackDetails(t.getInfo(),m.encodeTrackDetails(t));
            if(!"applemusic".equals(decoded.catalog)||Mirror.rank(t.getInfo(),
               new AudioTrackInfo("Khat","Someone",240000,"wrong",false,null))>=0)throw new AssertionError();
            var player=m.createPlayer();
            player.playTrack(decoded);
            var frame=player.provide(5,TimeUnit.SECONDS);
            if(frame==null||!yt.requests.get(0).equals("ytsearch:Khat Singer")||core.youtubeMatches.sum()!=1||
                core.retries.sum()!=1)throw new AssertionError("YouTube-first recovery failed");
            player.destroy();
            for(String engine:List.of("gaana","soundcloud","youtube")){
                core.until.clear();
                for(String other:List.of("gaana","soundcloud","youtube"))
                    if(!other.equals(engine))core.until.put(other,Long.MAX_VALUE);
                var pick=decoded.resolve();
                if(pick==null||!engine.equals(pick.getSourceManager().getSourceName()))throw new AssertionError(engine);
            }
            core.until.clear();
            if(!(m.loadItemSync("spsearch:Missing") instanceof AudioPlaylist)||core.textFallbacks.sum()!=1)
                throw new AssertionError("Text fallback");
            if(Mirror.rank(new AudioTrackInfo("Kesariya (From Brahmastra)","Pritam, Arijit Singh & Amitabh",268165,"id",false,null),
                new AudioTrackInfo("Kesariya","Arijit Singh - Topic",268000,"yt",false,null))<90)throw new AssertionError();
            var key=AmazonCatalog.key("https://music.amazon.in/tracks/B000000001?musicTerritory=IN");
            String html="<input class=trackAsin value=B000000001><input id=ALBUM_TITLE value=Movie>"+
                "<span class=trackTitle>Movie - Song</span><span class=trackArtist>Singer</span>";
            if(!AmazonCatalog.parse(key,html).title.equals("Song")||
                AmazonCatalog.parse(key,html.replace("B000000001","B000000002"))!=null||
                !Mirror.query(new AudioTrackInfo("Mashooqa (From Cocktail 2)","Pritam, Singer",230070,"id",false,null))
                 .equals("Mashooqa Pritam"))throw new AssertionError("Catalog metadata");
            System.out.println("3 catalogs, aliases, lazy albums, URL parsing, codec, YouTube-first and alternate frame passed");
        }finally{m.shutdown();}
    }
}
