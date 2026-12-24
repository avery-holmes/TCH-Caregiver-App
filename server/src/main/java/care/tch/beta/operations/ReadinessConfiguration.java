package care.tch.beta.operations;

import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("shared-session")
@ConditionalOnProperty(name = "tch.readiness.enabled", havingValue = "true")
public class ReadinessConfiguration {
    @Bean ReadinessProbe readinessProbe(@Qualifier("applicationDataSource") DataSource application,
            @Qualifier("sessionDataSource") DataSource sessions, ApplicationAvailability availability) {
        var app = new JdbcTemplate(application); app.setQueryTimeout(1);
        var session = new JdbcTemplate(sessions); session.setQueryTimeout(1);
        return new ReadinessProbe(app, session, availability);
    }
}
