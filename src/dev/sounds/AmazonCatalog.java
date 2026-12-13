package dev.sounds;

import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import org.jsoup.Jsoup;

final class AmazonCatalog {
    private static final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private static final Semaphore slots=new Semaphore(4);
    record Key(String host,String id){}
    static Key key(String link){
        if(!"amazonmusic".equals(Mirror.host(link)))return null;
        var uri=URI.create(link);
        String path=uri.getPath(),id="";
        if(path.matches("/tracks?/[A-Za-z0-9]{10}/?"))id=path.split("/")[2];
        else if(path.matches("/albums?/[A-Za-z0-9]{10}/?")&&uri.getRawQuery()!=null){
            for(String pair:uri.getRawQuery().split("&"))
                if(pair.matches("trackAsin=[A-Za-z0-9]{10}"))id=pair.substring(10);
        }
        return id.isEmpty()?null:new Key(uri.getHost().toLowerCase(Locale.ROOT),id.toUpperCase(Locale.ROOT));
    }
    static AudioTrackInfo parse(Key key,String html){
        var doc=Jsoup.parse(html);
        if(!key.id.equals(doc.select("input.trackAsin").val()))return null;
        String title=doc.select(".trackTitle").text().replaceAll("(?i)\\s*\\[explicit\\]$","").strip();
        String album=doc.select("#ALBUM_TITLE").val();
        if(!album.isBlank()&&title.startsWith(album+" - "))title=title.substring(album.length()+3).strip();
        String artist=doc.select(".trackArtist").text();
        if(title.isBlank()||artist.isBlank())return null;
        var image=doc.select(".imageContainer img").attr("src");
        return new AudioTrackInfo(title,artist,0,key.id,false,"https://"+key.host+"/tracks/"+key.id,
            image.startsWith("https://")?image:null,null);
    }
    static Mirror load(Sounds core,Key key){
        if(!slots.tryAcquire())return null;
        try{
            var req=HttpRequest.newBuilder(URI.create("https://"+key.host+"/embed/"+key.id))
                .timeout(Duration.ofSeconds(5)).header("Accept","text/html").build();
            for(int attempt=0;attempt<2;attempt++){
                try{
                    var resp=client.send(req,HttpResponse.BodyHandlers.ofString());
                    if(resp.statusCode()==200){
                        var info=parse(key,resp.body());
                        if(info!=null)return new Mirror(core,"amazonmusic",info);
                    }else if(resp.statusCode()<500)return null;
                }catch(java.io.IOException failure){if(attempt==1)throw failure;}
                if(attempt==0)Thread.sleep(150);
            }
            return null;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return null;}
        catch(Exception e){core.failures.increment();return null;}
        finally{slots.release();}
    }
}
