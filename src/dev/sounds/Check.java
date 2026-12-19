package dev.sounds;
import java.lang.reflect.Proxy;
import java.util.List;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.*;
public class Check {
 public static void main(String[] args) throws Throwable {
   if(!"Test Author|123".equals(AppleCatalog.match("{\"results\":[{\"trackName\":\"Test\",\"artistName\":\"Author\",\"trackTimeMillis\":123000}]}")))throw new AssertionError();
   if(Sounds.score("Kesariya Arijit","Kesariya","Arijit",240,241000)!=115 ||
      Sounds.score("Kesariya","Kesariya cover","artist",0,0)!=70 ||
      Sounds.score("केसरिया","केसरिया","गायक",0,0)!=100 ||
      Sounds.score("Song","Song","artist",180,250000)!=55 ||
      Sounds.score("Song live","Song live","artist",0,0)!=100)throw new AssertionError();
   Sounds core=new Sounds();
   for(var entry:Routes.prefixes.entrySet()){
       String result=core.routes.resolve(entry.getKey()+":Test");
       if(!result.equals(entry.getValue()+":Test"))throw new AssertionError();
   }
   if(Routes.https("file:///tmp/audio")||!Routes.https("https://example.org/audio.mp3"))throw new AssertionError();
   AudioTrack track=(AudioTrack)Proxy.newProxyInstance(Check.class.getClassLoader(),new Class[]{AudioTrack.class},
       (obj,method,params)->switch(method.getName()){
          case "getInfo" -> new AudioTrackInfo("Kesariya","Arijit",241000L,"id",false,"https://example.org");
          case "getDuration" -> 241000L;
          case "makeClone" -> obj;
          default -> null;
       });
   AudioSourceManager source=(AudioSourceManager)Proxy.newProxyInstance(Check.class.getClassLoader(),new Class[]{AudioSourceManager.class},
       (obj,method,params)->method.getName().equals("getSourceName")?"youtube":((AudioReference)params[1]).identifier.startsWith("ytsearch:")?track:null);
   AudioPlayerManager mgr=(AudioPlayerManager)Proxy.newProxyInstance(Check.class.getClassLoader(),new Class[]{AudioPlayerManager.class},
       (obj,method,params)->List.of(core,source));
   var req=new AudioReference("sounds:Kesariya Arijit|240",null);
   if(core.loadItem(mgr,req)!=track||core.loadItem(mgr,req)!=track||core.hits.sum()!=1||
      core.loadItem(mgr,new AudioReference("unrelated",null))!=null||
      core.loadItem(mgr,new AudioReference("sounds:Unknown",null))!=AudioReference.NO_TRACK)
       throw new AssertionError();
   CheckPlayback.test();
   CheckMirror.test();
   CheckPublic.test();
   CheckStudio.test();
   CheckMaster.test();
   CheckResume.test();
   CheckStability.test();
   CheckEngine.test();
   CheckFilter.test();
   System.out.println("Ranking, fallback, cache, prefix isolation and no-match checks passed");
 }
}
