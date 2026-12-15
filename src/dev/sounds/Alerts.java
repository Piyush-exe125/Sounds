package dev.sounds;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/** Optional aggregate notice. Never send track, user or credential data. */
final class Alerts {
    private static final AtomicLong next=new AtomicLong();
    private static final String url=System.getenv("SOUNDS_DISCORD_WEBHOOK");
    static void notifyCooldown(String name,boolean login,int seconds){
        if(url==null||!url.matches("https://discord[.]com/api/webhooks/[0-9]+/[A-Za-z0-9_-]+")
            ||!name.matches("[a-zA-Z0-9_-]+"))return;
        long now=System.currentTimeMillis(),prev=next.get();
        if(now<prev||!next.compareAndSet(prev,now+60000))return;
        String reason=login?"login required":"repeated playback failures";
        String body="{\"content\":\"Sounds | "+name+" | "+reason+" | cooldown "+seconds+"s\"}";
        try{
            HttpRequest req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(4))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            Sender.client.sendAsync(req,HttpResponse.BodyHandlers.discarding());
        }catch(RuntimeException ignored){/* Alerts must never block recovery. */}
    }
    private static class Sender {static final HttpClient client=HttpClient.newHttpClient();}
}
