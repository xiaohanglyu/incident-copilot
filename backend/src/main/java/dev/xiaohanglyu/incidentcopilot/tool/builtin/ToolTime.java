package dev.xiaohanglyu.incidentcopilot.tool.builtin;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Set;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ToolTime {
    static final String DESCRIPTION = "An IANA time zone name, such as Europe/Berlin. Defaults to UTC.";
    static final String PATTERN = "^[A-Za-z][A-Za-z0-9_+\\-]*(/[A-Za-z0-9_+\\-]+)*$";
    static final int MAX_LENGTH = 64;

    private static final Set<String> ZONES = ZoneId.getAvailableZoneIds();

    @Bean
    Clock toolClock() {
        return Clock.systemUTC();
    }

    static String format(Instant instant, String timeZone) {
        String zone = timeZone == null ? "UTC" : timeZone;

        if (!ZONES.contains(zone)) {
            throw new DateTimeException("Invalid zone");
        }
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atZone(ZoneId.of(zone)));
    }
}
