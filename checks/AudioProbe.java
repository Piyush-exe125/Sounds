package dev.sounds;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManagers;
import com.sedmelluq.discord.lavaplayer.track.InternalAudioTrack;
import java.util.concurrent.TimeUnit;
import java.util.Arrays;

public class AudioProbe {
    public static void main(String[] files) throws Exception {
        var manager=new DefaultAudioPlayerManager();
        var core=new Sounds();
        try {
            new Bind(core).configure(manager);
            AudioSourceManagers.registerLocalSource(manager);
            for(String file:files){
                var track=(InternalAudioTrack)manager.loadItemSync(file);
                var player=manager.createPlayer();
                try {
                    if(file.endsWith(".mp4"))player.playTrack(new Instagram(core,track.getInfo()){
                        public void process(com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor e)throws Exception{
                            playFile(java.nio.file.Path.of(file),e);
                        }
                    });else player.playTrack(new Recovery(core,track));
                    int frames=0,nonSilent=0;
                    long last=-1;
                    for(int i=0;i<180;i++){
                        var f=player.provide(3,TimeUnit.SECONDS);
                        if(f==null||f.isTerminator())break;
                        if(f.getTimecode()<last||f.getDataLength()==0)throw new AssertionError("Invalid frame");
                        if(!Arrays.equals(f.getData(),f.getFormat().silenceBytes()))nonSilent++;
                        last=f.getTimecode();
                        frames++;
                    }
                    System.out.println(file+" frames="+frames+" nonSilent="+nonSilent+" endMs="+last);
                    if(last<1900||last>2100||nonSilent<90||frames<95||frames>105)throw new AssertionError("Invalid audio output");
                } finally {player.destroy();}
            }
        }finally{manager.shutdown();core.shutdown();}
    }
}
