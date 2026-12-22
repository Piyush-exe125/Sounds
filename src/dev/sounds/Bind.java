package dev.sounds;
import org.springframework.stereotype.Component;
import dev.arbjerg.lavalink.api.AudioPlayerManagerConfiguration;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;

@Component
public final class Bind implements AudioPlayerManagerConfiguration {
    @org.springframework.beans.factory.annotation.Value("${plugins.sounds.managedSoundcloud:false}")
    private boolean managed;
    @org.springframework.beans.factory.annotation.Autowired
    void settings(org.springframework.core.env.Environment env){
        String root="plugins.sounds.";
        sounds.mode=env.getProperty(root+"audio.mode","ultrapro").toLowerCase(java.util.Locale.ROOT);
        if(!Master.MODES.contains(sounds.mode)&&!java.util.Set.of("ultrapro","ultra","original","studio","cinema","basspro","night").contains(sounds.mode))
            throw new IllegalArgumentException("Invalid Sounds audio.mode");
        int headroom=limit(env.getProperty(root+"audio.masterHeadroomDb",Integer.class,0),0,9);
        sounds.metrics.ceiling=.86*Math.pow(10,-headroom/20.0);
        sounds.monitoring=env.getProperty(root+"monitoring.enabled",Boolean.class,true);
        sounds.meter.adaptive=env.getProperty(root+"playback.adaptiveBuffer",Boolean.class,true);
        sounds.publicMetadata=env.getProperty(root+"playback.publicMetadata",Boolean.class,true);
        sounds.instagram=env.getProperty(root+"instagram.enabled",Boolean.class,true);
        sounds.autoRecovery=env.getProperty(root+"playback.autoRecovery",Boolean.class,true);
        sounds.midTrackRecovery=env.getProperty(root+"playback.midTrackRecovery",Boolean.class,true);
        sounds.healthCheck=env.getProperty(root+"playback.providerHealthCheck",Boolean.class,true);
        var engine=sounds.engine;
        engine.enabled=env.getProperty(root+"engine.enabled",Boolean.class,true);
        engine.adaptive=env.getProperty(root+"engine.adaptivePriority",Boolean.class,true);
        engine.validate=env.getProperty(root+"engine.formatValidation",Boolean.class,true);
        engine.preferOpus=env.getProperty(root+"audio.preferOpus",Boolean.class,true);
        engine.cooldownSeconds=limit(env.getProperty(root+"engine.clientCooldownSeconds",Integer.class,45),5,300);
        sounds.fast.overloadProtection=env.getProperty(root+"protection.overloadProtection",Boolean.class,true);
        sounds.fast.fallbackDelayMs=limit(env.getProperty(root+"playback.fallbackDelayMs",Integer.class,500),250,5000);
        var policy=sounds.stability;
        policy.strict=env.getProperty(root+"mirror.strictVersions",Boolean.class,true);
        policy.refresh=env.getProperty(root+"playback.streamRefresh",Boolean.class,true);
        policy.warm=env.getProperty(root+"playback.warmFallback",Boolean.class,true);
        policy.retries=limit(env.getProperty(root+"playback.maxRetries",Integer.class,2),0,4);
        policy.budget=limit(env.getProperty(root+"playback.mirrorTimeoutMs",Integer.class,4000),500,10000);
        policy.cooldown=limit(env.getProperty(root+"protection.cooldownSeconds",Integer.class,90),5,300);
        policy.maxParallel=limit(env.getProperty(root+"protection.maxConcurrentPerProvider",Integer.class,4),1,8);
        var f=sounds.fast;
        f.parallel=env.getProperty(root+"playback.parallelSearch",Boolean.class,true);
        f.enabled=env.getProperty(root+"cache.enabled",Boolean.class,true);
        f.maxEntries=Math.max(1,Math.min(2000,env.getProperty(root+"cache.maxEntries",Integer.class,512)));
        f.trackTTL=Math.max(1,Math.min(3600,env.getProperty(root+"cache.trackTTL",Integer.class,600)));
        f.playlistTTL=Math.max(1,Math.min(900,env.getProperty(root+"cache.playlistTTL",Integer.class,300)));
    }
    private static int limit(int n,int low,int high){return Math.max(low,Math.min(high,n));}
    private final Sounds sounds;
    public Bind(Sounds sounds){this.sounds=sounds;}
    public AudioPlayerManager configure(AudioPlayerManager manager){
        if(sounds.manager!=manager&&sounds.monitoring)sounds.meter.install(manager.getConfiguration());
        sounds.manager=manager;
        if(managed && manager.getSourceManagers().stream().noneMatch(src->"soundcloud".equals(src.getSourceName())))
            manager.registerSourceManager(com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudAudioSourceManager.createDefault());
        return manager;
    }
}
