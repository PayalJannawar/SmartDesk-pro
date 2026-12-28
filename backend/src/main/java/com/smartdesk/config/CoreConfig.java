package com.smartdesk.config;

import com.smartdesk.dsa.DispatchQueues;
import com.smartdesk.dsa.ServiceGraph;
import com.smartdesk.dsa.SlaClock;
import com.smartdesk.event.EventBus;
import com.smartdesk.service.LiveFeedSubscriber;
import com.smartdesk.service.NotificationSubscriber;
import com.smartdesk.service.Notifier;
import com.smartdesk.service.RuleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the pure-Java core (clock, queues, graph, event bus) into Spring and registers who listens to what.
 * Subscriber ORDER matters and is fixed here: notifications first, then the live feed, then business rules
 * (rules may publish new events, which are handled after the current one reached everybody).
 */
@Configuration
public class CoreConfig {
    private static final Logger log = LoggerFactory.getLogger(CoreConfig.class);

    @Bean
    SlaClock slaClock(@Value("${smartdesk.time-scale:1}") double timeScale) { return new SlaClock(timeScale); }

    @Bean
    DispatchQueues dispatchQueues() { return new DispatchQueues(); }

    @Bean
    ServiceGraph serviceGraph() { return new ServiceGraph(); }

    @Bean
    EventBus eventBus(Notifier notifier, ObjectProvider<RuleService> rules) {
        EventBus bus = new EventBus(8, (who, t) -> log.warn("event subscriber '{}' failed", who, t));
        bus.subscribe("notifications", new NotificationSubscriber(notifier));
        bus.subscribe("live-feed", new LiveFeedSubscriber(notifier));
        // looked up lazily: the engine needs the bus and the rules need the engine, so the bus must not need the rules at construction time
        bus.subscribe("rules", (e, ctx) -> rules.getObject().onEvent(e, ctx));
        return bus;
    }
}
