package dev.sounds;

import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;

final class CheckPublic {
    static void test()throws Exception{
        String song="https://www.shazam.com/song/123/sample";
        var key=PublicCatalog.key(song+"?ref=share");
        if(key==null||!key.url().equals(song)||PublicCatalog.key("https://www.shazam.com.example.org/song/123/sample")!=null||
           PublicCatalog.key("https://audiomack.com:8443/a/song/b")!=null||PublicCatalog.key("https://www.jiosaavn.com/song/title/abcd1234")==null)
            throw new AssertionError("host validation");
        String data="""
          <script type="application/ld+json">
          {"@type":"MusicRecording","url":"https://www.shazam.com/song/123/sample","name":"Song",
           "byArtist":{"name":"Artist"},"isrcCode":"AB1234567890","duration":"PT3M15S"}
          </script>
          """;
        var track=PublicCatalog.parse(key,data);
        if(track==null||track.length!=195000||PublicCatalog.parse(key,data.replace("/123/","/124/"))!=null)
            throw new AssertionError("canonical recording");
        var other=PublicCatalog.info(key,"Song","Artist",195000,"","AB1234567891");
        var preview=PublicCatalog.info(key,"Song","Artist",30000,"","AB1234567890");
        if(Mirror.rank(track,other)>=0||Mirror.rank(track,preview)>=0||Mirror.rank(track,track)!=200)
            throw new AssertionError("short preview / conflicting ISRC");
        var video=PublicCatalog.video("abcdefghijk");
        var info=PublicCatalog.parse(video,"""
            {"provider_name":"YouTube","type":"video","title":"Khat (Official Video)","author_name":"Singer - Topic"}
            """);
        if(!info.title.equals("Khat")||!info.author.equals("Singer"))throw new AssertionError("oEmbed");
        var core=new Sounds();
        String ig=Instagram.page("https://instagram.com/reels/AB_CD1234/?igsh=share");
        if(!"https://www.instagram.com/reel/AB_CD1234/".equals(ig)||Instagram.page("https://instagram.com.bad.test/reel/AB_CD1234/")!=null||
            Instagram.video("<meta property=og:video content=https://x.cdninstagram.com/video.mp4>")==null||
            Instagram.video("<meta property=og:video content=https://x.cdninstagram.com.bad.test/video.mp4>")!=null)throw new AssertionError("Instagram validation");
        var reel=new Instagram(core,new com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo("Reel","Instagram",0,"AB_CD1234",false,ig));
        var m=new DefaultAudioPlayerManager();
        try{
            new Bind(core).configure(m);
            m.registerSourceManager(core);
            if(!(m.decodeTrackDetails(reel.getInfo(),m.encodeTrackDetails(reel)) instanceof Instagram))throw new AssertionError("reel codec");
            m.registerSourceManager(new CheckPlayback.Fake("gaana"));
            var hits=Sounds.tracks(core.loadItem(m,new com.sedmelluq.discord.lavaplayer.track.AudioReference("jssearch:Khat Singer",null)));
            if(hits.isEmpty()||!(hits.get(0) instanceof Recovery r)||!"gaana".equals(r.primary.getSourceManager().getSourceName()))
                throw new AssertionError("keyless jssearch without YouTube");
            var jio=PublicCatalog.key("https://www.jiosaavn.com/song/khat/abcd1234?ref=share");
            var songInfo=PublicCatalog.parse(jio,data.replace(song,jio.url()).replace("Song","Khat").replace("Artist","Singer").replace("bySinger","byArtist").replace("PT3M15S","PT4M"));
            if(songInfo==null||new Mirror(core,jio.catalog(),songInfo).resolve()==null)throw new AssertionError("Jio public metadata match");
            var t=new Mirror(core,video.catalog(),info);
            var decoded=(Mirror)m.decodeTrackDetails(t.getInfo(),m.encodeTrackDetails(t));
            var selected=decoded.resolve();
            if(selected!=null)throw new AssertionError("legacy YouTube mirror");
        }finally{m.shutdown();}
        System.out.println("Public catalog IDs, codec, ISRC, preview rejection, oEmbed and alternate match passed");
    }
}
