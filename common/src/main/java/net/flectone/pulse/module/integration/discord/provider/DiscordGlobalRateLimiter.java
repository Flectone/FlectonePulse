package net.flectone.pulse.module.integration.discord.provider;

import discord4j.common.operator.RateLimitOperator;
import discord4j.rest.request.GlobalRateLimiter;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.time.Duration;

public final class DiscordGlobalRateLimiter implements GlobalRateLimiter {

    private final RateLimitOperator<Integer> operator;
    private final Scheduler scheduler;
    private volatile long limitedUntil;

    public DiscordGlobalRateLimiter(Scheduler scheduler) {
        this.scheduler = scheduler;
        this.operator = new RateLimitOperator<>(50, Duration.ofSeconds(1), scheduler, scheduler);
    }

    @Override
    public Mono<Void> rateLimitFor(Duration duration) {
        return Mono.fromRunnable(() -> limitedUntil = System.nanoTime() + duration.toNanos());
    }

    @Override
    public Mono<Duration> getRemaining() {
        return Mono.fromCallable(() -> Duration.ofNanos(limitedUntil - System.nanoTime()));
    }

    @Override
    public <T> Flux<T> withLimiter(Publisher<T> stage) {
        return Mono.just(0)
                .transform(operator)
                .then(getRemaining())
                .filter(delay -> delay.toNanos() > 0L)
                .flatMapMany(delay -> Mono.delay(delay, scheduler).flatMapMany(_ -> Flux.from(stage)))
                .switchIfEmpty(stage);
    }

}
