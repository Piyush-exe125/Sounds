package dev.sounds;
import org.springframework.context.annotation.*;
@Configuration(proxyBeanMethods=false)
@ComponentScan(basePackages={"com.slugyzeon.plugin","com.github.topi314.lavasrc","dev.lavalink.youtube.plugin"})
@PropertySource("classpath:sounds-defaults.properties")
public class Bundle {}
