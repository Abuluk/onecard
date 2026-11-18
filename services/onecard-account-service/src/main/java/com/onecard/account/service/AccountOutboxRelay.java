package com.onecard.account.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import com.onecard.account.mapper.AccountOutboxMapper;
import com.onecard.account.mapper.AccountOutboxMapper.PendingEvent;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class AccountOutboxRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccountOutboxRelay.class);
    private static final long[] RETRY_SECONDS = {1, 2, 5, 10, 30};
    private static final int CLAIM_SECONDS = 60;
    private static final int CLAIM_BATCH_SIZE = 100;
    private static final int ACK_BATCH_SIZE = 100;
    private final AccountOutboxMapper mapper;
    private final TransactionTemplate transaction;
    private final AccountEventPublisher publisher;
    private final int batchSize;
    private final int manualReviewAfter;

    public AccountOutboxRelay(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            AccountEventPublisher publisher,
            int batchSize,
            int manualReviewAfter) {
        this.mapper = new AccountOutboxMapper(jdbc);
        this.transaction = new TransactionTemplate(transactionManager);
        this.publisher = publisher;
        this.batchSize = batchSize;
        this.manualReviewAfter = manualReviewAfter;
    }

    @Scheduled(fixedDelayString = "${onecard.outbox.poll-delay-ms:100}")
    public void publishPending() {
        List<PendingEvent> events = mapper.pending(batchSize);
        List<PendingEvent> published = new ArrayList<>(ACK_BATCH_SIZE);
        for (int offset = 0; offset < events.size(); offset += CLAIM_BATCH_SIZE) {
            List<PendingEvent> candidates = events.subList(offset,
                    Math.min(offset + CLAIM_BATCH_SIZE, events.size()));
            for (PendingEvent event : claim(candidates)) {
                PublishResult result = publish(event);
                if (result == PublishResult.PUBLISHED) published.add(event);
                if (!published.isEmpty() && (published.size() == ACK_BATCH_SIZE || result == PublishResult.FAILED)) {
                    mapper.acknowledge(published);
                    published.clear();
                }
            }
        }
        if (!published.isEmpty()) mapper.acknowledge(published);
    }

    private List<PendingEvent> claim(List<PendingEvent> candidates) {
        Integer count = transaction.execute(status -> {
            int result = mapper.claimBatch(candidates, CLAIM_SECONDS);
            if (result < 0 || result > candidates.size()) throw new IllegalStateException("Invalid outbox claim count");
            if (result > 0 && result < candidates.size()) {
                // A partial count cannot identify which candidates this relay owns.
                status.setRollbackOnly();
                return null;
            }
            return result;
        });
        if (count != null) return count == 0 ? List.of() : candidates;
        List<PendingEvent> claimed = new ArrayList<>(candidates.size());
        for (PendingEvent item : candidates) {
            if (mapper.claim(item, CLAIM_SECONDS) == 1) {
                claimed.add(item);
            }
        }
        return claimed;
    }

    private PublishResult publish(PendingEvent item) {
        // The attempt number fences stale senders after an expired claim is acquired again.
        int attempts = item.attempts() + 1;

        Exception failure = null;
        try {
            publisher.publish(item.event());
        } catch (Exception exception) {
            failure = exception;
        }
        if (failure == null) {
            return PublishResult.PUBLISHED;
        }

        boolean manualReview = attempts >= manualReviewAfter;
        int retryDelay = retryDelaySeconds(attempts);
        String status = manualReview ? "MANUAL_REVIEW" : "PENDING";
        String error = failure.getClass().getSimpleName();
        int updated = mapper.failed(item, status, retryDelay, error);
        if (updated != 1) return PublishResult.FAILED;
        if (manualReview) {
            LOGGER.error("Account outbox event requires manual review eventId={} attempts={} errorType={}",
                    item.event().eventId(), attempts, error);
        } else {
            LOGGER.warn("Account outbox publish failed eventId={} attempts={} retryAfterSeconds={} errorType={}",
                    item.event().eventId(), attempts, retryDelay, error);
        }
        return PublishResult.FAILED;
    }

    private static int retryDelaySeconds(int attempts) {
        if (attempts <= RETRY_SECONDS.length) return Math.toIntExact(RETRY_SECONDS[attempts - 1]);
        return ThreadLocalRandom.current().nextInt(30, 61);
    }

    private enum PublishResult {
        PUBLISHED, FAILED
    }
}
