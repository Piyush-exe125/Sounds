package dev.sounds;

import com.fasterxml.jackson.databind.*;
import com.sedmelluq.discord.lavaplayer.track.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.jsoup.Jsoup;

// Only public song pages on fixed hosts. Never forward node or account credentials.
final class PublicCatalog {
    static final Set<String> NAMES=Set.of("shazam","audiomack","jiosaavn","youtube-public");
    private static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Semaphore SLOTS=new Semaphore(6);
    record Key(String catalog,String id,String url){}
    static Key key(String link){
        if(link==null||link.length()>2048)return null;
        try{
            URI u=URI.create(link);
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getPort()!=-1)return null;
            String host=u.getHost().toLowerCase(Locale.ROOT),path=u.getRawPath().replaceFirst("/$","");
            if(path.length()>480||path.contains("..")||!path.matches("/[a-zA-Z0-9_%./~-]+"))return null;
            String[] parts=path.split("/");
            if((host.equals("shazam.com")||host.equals("www.shazam.com"))&&path.matches("/(?:[a-z]{2}(?:-[a-z]{2})?/)?(?:song|track)/[0-9]{1,18}(?:/[^/]+)?")){
                for(int i=1;i<parts.length;i++)if(parts[i].matches("[0-9]{1,18}"))
                    return new Key("shazam",parts[i],"https://www.shazam.com"+path);
            }
            if((host.equals("audiomack.com")||host.equals("www.audiomack.com"))&&path.matches("/[a-zA-Z0-9_-]+/song/[^/]+"))
                return new Key("audiomack",path.substring(1),"https://audiomack.com"+path);
            if((host.equals("www.jiosaavn.com")||host.equals("jiosaavn.com"))&&path.matches("/song/[^/]+/[a-zA-Z0-9_-]{5,40}"))
                return new Key("jiosaavn",parts[3],"https://www.jiosaavn.com"+path);
        }catch(IllegalArgumentException ignored){}
        return null;
    }
    static Key video(String id){
        if(id==null||!id.matches("[A-Za-z0-9_-]{11}"))throw new IllegalArgumentException();
        return new Key("youtube-public",id,"https://www.youtube.com/watch?v="+id);
    }
    static AudioItem load(Sounds core,Key key){
        return core.fast.cached("public:"+key.url(),()->{
            if(!SLOTS.tryAcquire())return null;
            try{
                boolean video=key.catalog().equals("youtube-public");
                String url=video?"https://www.youtube.com/oembed?url="+key.url()+"&format=json":key.url();
                var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).build();
                var response=HTTP.send(request,HttpResponse.BodyHandlers.ofString());
                if(response.statusCode()!=200||response.body().length()>(video?32768:2000000))return null;
                var info=parse(key,response.body());
                if(info==null)return null;
                core.publicMatches.increment();
                return new Mirror(core,key.catalog(),info);
            }catch(InterruptedException ex){Thread.currentThread().interrupt();return null;}
            catch(Exception ex){core.failures.increment();return null;}
            finally{SLOTS.release();}
        });
    }
    static AudioTrackInfo parse(Key k,String body)throws Exception{
        if(k.catalog().equals("youtube-public")){
            var json=JSON.readTree(body);
            if(!"video".equals(json.path("type").asText())||!"YouTube".equals(json.path("provider_name").asText()))return null;
            String title=json.path("title").asText(""),artist=Backup.credited(title);
            if(artist.isBlank())artist=json.path("author_name").asText("").replaceFirst("(?i) - topic$","");
            return info(k,Backup.title(title),artist,0,json.path("thumbnail_url").asText(""),"");
        }
        var doc=Jsoup.parse(body);
        var canonical=doc.select("meta[property=og:url]").attr("content");
        if(!canonical.isBlank()&&!matches(k,canonical))return null;
        for(var tag:doc.select("script[type=application/ld+json]")){
            JsonNode root;
            try{root=JSON.readTree(tag.data());}catch(Exception ignored){continue;}
            if(root==null)continue;
            if(root.has("@graph"))root=root.get("@graph");
            Iterable<JsonNode> rows=root.isArray()?root:List.of(root);
            for(JsonNode row:rows){
                if(!row.path("@type").asText().equals("MusicRecording"))continue;
                String u=row.path("url").asText(canonical);
                if(!matches(k,u))continue;
                var a=row.path("byArtist");
                if(a.isArray())a=a.path(0);
                String artist=a.isTextual()?a.asText():a.path("name").asText("");
                long length=0;
                try{length=Duration.parse(row.path("duration").asText()).toMillis();}catch(RuntimeException ignored){}
                var track=info(k,row.path("name").asText(""),artist,length,row.path("image").asText(""),row.path("isrcCode").asText(""));
                if(track!=null)return track;
            }
        }
        if(canonical.isBlank()||!"music.song".equals(doc.select("meta[property=og:type]").attr("content")))return null;
        String artist=doc.select("meta[property=music:musician]").attr("content");
        if(artist.contains("://"))return null;
        String title=doc.select("meta[property=og:title]").attr("content").split(" by ",2)[0];
        long seconds=0;
        try{seconds=Long.parseLong(doc.select("meta[property=music:duration]").attr("content"));}catch(NumberFormatException ignored){}
        return info(k,title,artist,seconds*1000,doc.select("meta[property=og:image]").attr("content"),"");
    }
    static boolean matches(Key expected,String url){
        var got=key(url);
        return got!=null&&expected.catalog.equals(got.catalog)&&expected.id.equals(got.id);
    }
    static AudioTrackInfo info(Key k,String title,String artist,long length,String art,String isrc){
        if(title.isBlank()||artist.isBlank()||title.length()>400||artist.length()>300)return null;
        return new AudioTrackInfo(title.strip(),artist.strip(),length>0&&length<86400000?length:0,k.id,false,k.url,
            art.startsWith("https://")&&art.length()<1024?art:null,Mirror.validIsrc(isrc)?isrc:null);
    }
}
