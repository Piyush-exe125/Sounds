package dev.sounds;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.Semaphore;

final class AppleCatalog {
    private static final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final Semaphore slots=new Semaphore(3);
    private static final ObjectMapper mapper=new ObjectMapper();
    static String match(String body) throws Exception {
        var row=mapper.readTree(body).path("results").path(0);
        String title=row.path("trackName").asText("").replace('|',' ').strip();
        String artist=row.path("artistName").asText("").replace('|',' ').strip();
        if(title.isBlank()||artist.isBlank())return null;
        return title+" "+artist+"|"+row.path("trackTimeMillis").asLong()/1000;
    }
    static String search(String query) {
        if(query.isBlank()||!slots.tryAcquire())return null;
        try{
            String url="https://itunes.apple.com/search?country=IN&entity=song&limit=1&term="+Api.enc(query);
            var req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(6)).build();
            var resp=client.send(req,HttpResponse.BodyHandlers.ofString());
            return resp.statusCode()==200?match(resp.body()):null;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return null;}
        catch(Exception e){return null;}
        finally{slots.release();}
    }
}
