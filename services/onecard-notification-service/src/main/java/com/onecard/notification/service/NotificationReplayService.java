package com.onecard.notification.service;

import com.onecard.common.exception.BizException;
import com.onecard.notification.dto.NotificationReplayDTO;
import com.onecard.notification.mapper.NotificationDeliveryMapper;
import com.onecard.notification.vo.NotificationDeadLetterVO;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class NotificationReplayService {
    private final NotificationDeliveryMapper mapper;
    private final Clock clock;

    @Autowired
    public NotificationReplayService(NotificationDeliveryMapper mapper) {
        this(mapper, Clock.systemUTC());
    }

    NotificationReplayService(NotificationDeliveryMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public List<NotificationDeadLetterVO> listDeadLetters() {
        return mapper.listDeadLetters(100);
    }

    @Transactional
    public String replay(UUID notificationId, @Valid NotificationReplayDTO request) {
        String digest = digest(notificationId + "|" + request.idempotencyKey() + "|" + request.actorRef());
        Instant now = clock.instant();
        if (!mapper.insertReplay(request.idempotencyKey(), notificationId, request.actorRef(), digest, now)) {
            String existingDigest = mapper.replayRequestDigest(request.idempotencyKey());
            if (digest.equals(existingDigest)) return "DUPLICATE";
            throw new BizException("IDEMPOTENCY_CONFLICT", "Replay key was already used for another request");
        }
        String result = mapper.replay(notificationId, now) ? "REPLAYED" : "NOT_REPLAYABLE";
        mapper.completeReplay(request.idempotencyKey(), result, result, now);
        return result;
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
