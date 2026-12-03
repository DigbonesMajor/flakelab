package dev.flakelab.flakiness;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("flakelab.known-flakes")
record KnownFlakeProperties(boolean cacheEnabled, Duration cacheTtl, Duration forgetAfter) {}
