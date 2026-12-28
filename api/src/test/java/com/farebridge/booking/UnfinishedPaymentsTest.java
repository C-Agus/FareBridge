package com.farebridge.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** BKG-02: other tests turn the job off and call it themselves, so this one checks that it runs with our real settings. */
class UnfinishedPaymentsTest {

    @Test
    void runsEveryMinute() throws IOException {
        try (var context = new AnnotationConfigApplicationContext()) {
            new YamlPropertySourceLoader()
                    .load("application", new ClassPathResource("application.yml"))
                    .forEach(context.getEnvironment().getPropertySources()::addLast);
            context.registerBean(BookingRepository.class, () -> mock(BookingRepository.class));
            context.registerBean(CheckoutService.class, () -> mock(CheckoutService.class));
            context.register(UnfinishedPayments.class);
            context.refresh();

            assertThat(context.getBean(ScheduledTaskHolder.class).getScheduledTasks())
                    .extracting(ScheduledTask::getTask)
                    .singleElement()
                    .isInstanceOfSatisfying(
                            CronTask.class, task -> assertThat(task.getExpression()).isEqualTo("0 * * * * *"));
        }
    }
}
