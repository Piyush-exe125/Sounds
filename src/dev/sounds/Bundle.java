package dev.sounds;
import org.springframework.context.annotation.*;
@Configuration(proxyBeanMethods=false)
@ComponentScan(basePackages={"com.slugyzeon.plugin","com.github.topi314.lavasrc","dev.lavalink.youtube.plugin"})
@PropertySource("classpath:sounds-defaults.properties")
public class Bundle {
    @Bean
    static org.springframework.beans.factory.config.BeanFactoryPostProcessor youtubeDefaults(
            org.springframework.core.env.ConfigurableEnvironment env){
        return factory->{
            boolean oauth=env.getProperty("plugins.youtube.oauth.enabled",Boolean.class,false);
            var names=new java.util.ArrayList<>(java.util.List.of("MUSIC","WEB","MWEB","WEBEMBEDDED","ANDROID_VR"));
            if(oauth)names.add(1,"TV");
            var defaults=new java.util.LinkedHashMap<String,Object>();
            for(int i=0;i<names.size();i++)defaults.put("plugins.youtube.clients["+i+"]",names.get(i));
            env.getPropertySources().addLast(new org.springframework.core.env.MapPropertySource("soundsYoutubeDefaults",defaults));
            Mirror.log.info("Sounds YouTube defaults OAuth enabled={} (authentication not verified)",oauth);
        };
    }
}
