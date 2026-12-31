package vn.darqpl.licham.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /**
     * A clock fixed to Vietnam time. All "today" and "this month" decisions go through this bean
     * instead of the server's default timezone, which on most VPS hosts is UTC or SGT.
     */
    @Bean
    public Clock clock(AppProperties properties) {
        return Clock.system(ZoneId.of(properties.getTimezone()));
    }
}
