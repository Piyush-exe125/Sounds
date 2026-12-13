package dev.sounds;
import org.springframework.stereotype.Component;
import dev.arbjerg.lavalink.api.AudioPlayerManagerConfiguration;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;

@Component
public final class Bind implements AudioPlayerManagerConfiguration {
    @org.springframework.beans.factory.annotation.Value("${plugins.sounds.managedSoundcloud:false}")
    private boolean managed;
    private final Sounds sounds;
    public Bind(Sounds sounds){this.sounds=sounds;}
    public AudioPlayerManager configure(AudioPlayerManager manager){
        sounds.manager=manager;
        if(managed && manager.getSourceManagers().stream().noneMatch(src->"soundcloud".equals(src.getSourceName())))
            manager.registerSourceManager(com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudAudioSourceManager.createDefault());
        return manager;
    }
}
