package codes.fsk.ask.config;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import lombok.RequiredArgsConstructor;

@Configuration
@RequiredArgsConstructor
public class StaticResourceConfig implements WebMvcConfigurer {

    private final AppProperties properties;
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String dir = properties.frontendDir();
        boolean directoryConfigured = dir != null && !dir.isBlank();
        if (directoryConfigured) {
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
