package com.autox.moderation.transparency;

import com.autox.api.error.ApiException;
import com.autox.scheduling.ScheduledTaskCoordinator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The yearly transparency figures (decision D9), for the public « Transparence » page and the
 * administrators' CSV.
 *
 * <p><b>Why a year is frozen.</b> The log the figures come from is not kept forever: statements of
 * reasons and notices from people not signed in go after 12 months, and everything about an account
 * goes with it. So the running year is recomputed every night and stored, and the night after it ends
 * it is computed one last time and frozen, before the retention sweep (4:20) reaches its first days. If
 * that last run comes late and finds less than the night before, the night before's figures stand.
 *
 * <p><b>The demonstration period.</b> Before {@code autox.transparency.launch-date} (or always, while it
 * is not set) the activity is tests and demonstrations, and the page says so. In the year of the launch,
 * the figures start on the launch day.
 */
@Service
public class TransparencyReports {

    static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private static final Logger log = LoggerFactory.getLogger(TransparencyReports.class);

    private final TransparencyRepository repository;
    private final ObjectMapper json;
    private final Clock clock;
    private final ScheduledTaskCoordinator coordinator;
    private final LocalDate launchDate;

    public TransparencyReports(TransparencyRepository repository, ObjectMapper json, Clock clock,
                               ScheduledTaskCoordinator coordinator,
                               @Value("${autox.transparency.launch-date:}") String launchDate) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
        this.coordinator = coordinator;
        this.launchDate = launchDate == null || launchDate.isBlank() ? null : LocalDate.parse(launchDate.strip());
    }

    /** The years the page offers, oldest first; the current one always. */
    @Transactional(readOnly = true)
    public List<Integer> years() {
        int current = LocalDate.ofInstant(clock.instant(), PARIS).getYear();
        TreeSet<Integer> years = new TreeSet<>(repository.storedYears());
        repository.firstActivity().map(first -> LocalDate.ofInstant(first, PARIS).getYear())
                .ifPresent(first -> {
                    for (int year = first; year <= current; year++) {
                        years.add(year);
                    }
                });
        years.add(current);
        return years.headSet(current, true).stream().toList();
    }

    /**
     * A year's figures: the running year computed now, a past one as frozen. 404 for a year outside the
     * page's range.
     */
    @Transactional(readOnly = true)
    public TransparencyFigures year(int year) {
        if (!years().contains(year)) {
            throw ApiException.notFound("Transparency figures for " + year);
        }
        Instant now = clock.instant();
        if (year == LocalDate.ofInstant(now, PARIS).getYear()) {
            return compute(year, now);
        }
        return repository.stored(year).map(this::read).orElseGet(() -> compute(year, now));
    }

    /** The year's figures from the log as it stands at {@code now}. */
    TransparencyFigures compute(int year, Instant now) {
        LocalDate first = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year + 1, 1, 1);
        // Before the launch (not set, later than this year, or still to come): all of it is demonstration.
        boolean demo = launchDate == null || !launchDate.isBefore(end)
                || launchDate.isAfter(LocalDate.ofInstant(now, PARIS));
        if (!demo && launchDate.isAfter(first)) {
            first = launchDate;
        }
        Instant from = first.atStartOfDay(PARIS).toInstant();
        Instant to = end.atStartOfDay(PARIS).toInstant();
        boolean inProgress = now.isBefore(to);
        if (inProgress) {
            to = now;
        }
        LocalDate lastDay = inProgress ? LocalDate.ofInstant(now, PARIS) : end.minusDays(1);
        return new TransparencyFigures(year, first, lastDay, inProgress, demo, now,
                repository.notices(from, to), repository.actions(from, to), repository.appeals(from, to),
                repository.detection(from, to), repository.accounts(from, to));
    }

    @Scheduled(cron = "${autox.scheduling.transparency-cron}", zone = "Europe/Paris")
    public void run() {
        coordinator.runExclusively("transparency", () -> refresh(clock.instant()));
    }

    /** Stores the running year, and freezes the years that are over and not frozen yet. */
    @Transactional
    public void refresh(Instant now) {
        int current = LocalDate.ofInstant(now, PARIS).getYear();
        store(compute(current, now), false);
        for (int year : years()) {
            if (year >= current) {
                continue;
            }
            Optional<TransparencyRepository.Stored> stored = repository.stored(year);
            if (stored.map(TransparencyRepository.Stored::finalised).orElse(false)) {
                continue;
            }
            TransparencyFigures fresh = compute(year, now);
            TransparencyFigures kept = stored.map(this::read)
                    .filter(earlier -> weight(earlier) > weight(fresh))
                    .orElse(fresh);
            store(kept, true);
            log.info("Transparency figures for {} frozen", year);
        }
    }

    /** How much of the log a set of figures saw: the retention sweep only ever lowers it. */
    private static long weight(TransparencyFigures figures) {
        return figures.notices().total() + figures.actions().total() + figures.appeals().received();
    }

    private void store(TransparencyFigures figures, boolean finalised) {
        try {
            repository.store(figures.year(), json.writeValueAsString(figures), figures.computedAt(), finalised);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Transparency figures could not be written as JSON", e);
        }
    }

    private TransparencyFigures read(TransparencyRepository.Stored stored) {
        try {
            TransparencyFigures figures = json.readValue(stored.figures(), TransparencyFigures.class);
            // Frozen: the year is over, whenever the figures were taken.
            return new TransparencyFigures(figures.year(), figures.from(), figures.to(), false, figures.demoPeriod(),
                    figures.computedAt(), figures.notices(), figures.actions(), figures.appeals(), figures.detection(),
                    figures.accounts());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored transparency figures for " + stored.year() + " are unreadable", e);
        }
    }
}
