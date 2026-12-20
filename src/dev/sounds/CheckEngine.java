package dev.sounds;
import java.util.*;
import java.io.*;
import java.lang.reflect.Proxy;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.clients.skeleton.Client;
import dev.lavalink.youtube.track.YoutubeAudioTrack;
import dev.lavalink.youtube.track.format.*;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import org.apache.http.entity.ContentType;

final class CheckEngine {
    static void check(boolean ok){if(!ok)throw new AssertionError("engine");}
    static StreamFormat audio(long rate,String url){
        return new StreamFormat(ContentType.parse("audio/webm; codecs=\"opus\""),251,rate,10000,2,url,null,null,null,true,false);
    }
    static Client client(String name,TrackFormats formats){
        return (Client)Proxy.newProxyInstance(Client.class.getClassLoader(),new Class<?>[]{Client.class},(p,m,a)->switch(m.getName()){
            case "getIdentifier"->name;
            case "supportsFormatLoading"->true;
            case "loadFormats"->{if(formats==null)throw new IOException("unavailable");yield formats;}
            default->m.getReturnType()==boolean.class?false:null;
        });
    }
    static void test()throws Throwable{
        var low=audio(64000,"https://example.org/a");
        var high=audio(150000,"https://example.org/b");
        var invalid=audio(250000,"invalid");
        var formats=new TrackFormats(List.of(low,high,invalid),null){
            public StreamFormat getBestFormat(){return low;}
        };
        var engine=new Engine();
        check(engine.choose(formats)==high);
        engine.preferOpus=false;
        check(engine.choose(formats)==low);
        engine.preferOpus=true;
        var first=client("WEB",null);
        var other=client("TVHTML5",formats);
        var manager=new YoutubeAudioSourceManager(first,other);
        try{
            var original=new YoutubeAudioTrack(new AudioTrackInfo("Song","Artist",123000,"abcdefghijk",false,null),manager);
            var track=engine.route(original);
            check(track!=original);
            var view=(YoutubeAudioSourceManager)track.getSourceManager();
            check(view.getCipherManager()==manager.getCipherManager());
            for(int i=0;i<2;i++)try{engine.observe(first,manager).loadFormats(manager,null,"abcdefghijk");throw new AssertionError();}
                catch(IOException expected){}
            var clients=view.getClients();
            check(clients[0].getIdentifier().equals("TVHTML5")&&manager.getClients()[0]==first);
            check(clients[0].loadFormats(view,null,"abcdefghijk").getBestFormat()==high);
            for(int i=0;i<2;i++){
                engine.begin();
                clients[0].loadFormats(view,null,"abcdefghijk");
                engine.finish(true);
            }
            check(engine.health(other).snapshot().get("failedAfterFormat")==2);
            check(engine.health(other).snapshot().get("deprioritizedMs")>0);
            engine.begin();
            clients[0].loadFormats(view,null,"abcdefghijk");
            engine.firstFrame();
            engine.finish(false);
            check(engine.health(other).snapshot().get("audioStarts")==1);
            check(engine.health(other).snapshot().get("deprioritizedMs")==0);
            var fresh=client("MWEB",formats);
            check(engine.ordered(new Client[]{fresh,other})[0]==other);
            engine.health(other).outcome(false,45);
            check(engine.ordered(new Client[]{fresh,other})[0]==fresh);
            engine.adaptive=false;
            check(view.getClients()[0].getIdentifier().equals("WEB"));
            engine.enabled=false;
            check(engine.route(original)==original);
            System.out.println("Engine client isolation, priority, URL validation, Opus and upstream switch passed");
        }finally{engine.close();manager.shutdown();}
    }
}
