package codes.fsk.ask.config;

import codes.fsk.ask.profile.AvatarStorageService;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class StaticResourceConfig implements WebMvcConfigurer {

    private final AppProperties properties;
    private final AvatarStorageService avatars;

    public StaticResourceConfig(AppProperties properties, AvatarStorageService avatars) {
        this.properties = properties;
        this.avatars = avatars;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/uploads/avatars/**")
                .addResourceLocations(avatars.directory().toUri().toString())
                .setCacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic());

        String dir = properties.frontendDir();
        if (dir != null && !dir.isBlank()) {
            String location = Path.of(dir).toAbsolutePath().normalize().toUri().toString();
            if (!location.endsWith("/")) {
                location += "/";
            }
            registry.addResourceHandler("/assets/**")
                    .addResourceLocations(location + "assets/")
                    .setCacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable());
            registry.addResourceHandler("/fonts/**")
                    .addResourceLocations(location + "fonts/")
                    .setCacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic());
            registry.addResourceHandler("/*.png", "/*.svg", "/*.ico", "/*.txt", "/*.webmanifest", "/*.json", "/*.xml", "/*.js")
                    .addResourceLocations(location)
                    .setCacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic());
        }
    }
}
