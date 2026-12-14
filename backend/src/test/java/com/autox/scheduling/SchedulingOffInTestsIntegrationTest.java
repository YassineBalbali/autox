package com.autox.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.support.AbstractIntegrationTest;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.Task;

/**
 * No job runs on its own schedule while the suite runs. The suite shares one application context
 * for longer than any sweeper's first delay; a sweeper firing in the middle of a test once removed
 * the very row that test had just set up. Tests run a sweeper by calling it.
 */
class SchedulingOffInTestsIntegrationTest extends AbstractIntegrationTest {

    /** Long enough that no suite run reaches it. */
    private static final Duration NEVER = Duration.ofDays(365);

    @Autowired List<ScheduledTaskHolder> holders;

    @Test
    @DisplayName("every scheduled job is off, or first due long after the suite has ended")
    void nothingRunsOnItsOwn() {
        List<Task> tasks = holders.stream().flatMap(holder -> holder.getScheduledTasks().stream())
                .map(ScheduledTask::getTask).toList();

        for (Task task : tasks) {
            String name = task.getRunnable().toString();
            // A HEAD on the bucket every 12 hours: it reads, it changes nothing a test sees.
            if (name.contains("StorageReadinessCheck")) {
                continue;
            }
            assertThat(task).as("%s runs on a schedule; switch it off in application-test.yml", name)
                    .isInstanceOf(IntervalTask.class);
            IntervalTask interval = (IntervalTask) task;
            assertThat(interval.getInitialDelayDuration()).as(name).isGreaterThanOrEqualTo(NEVER);
            assertThat(interval.getIntervalDuration()).as(name).isGreaterThanOrEqualTo(NEVER);
        }
    }
}
