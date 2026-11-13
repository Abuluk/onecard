# Phase 1 Business Platform Profiles Smoke

- Target: 
- Profiles: business-messaging
- Required pinned images were already present on the target Docker engine.
- RocketMQ 5.3.1 nameserver and broker health: healthy.
- RocketMQ container IDs: nameserver b43b4a2d42161e3a1b459a2d89f44307aad1e943d795e23f42368d04766191e5; broker 3c594e4ea361ccff9523529df6b056735d4668ca824ccd55fce60096fcaeecad
- Account outbox Java client published the same event twice; RocketMQ delivered both copies with the stable event ID. The isolated Maven runner uses JDK 21 compatibility mode; the main build remains pinned to JDK 25.
- RocketMQ broker stop/start recovery: confirmed stopped, returned to healthy in 7s (180s bound); nameserver remained healthy.
- No Phase 1 business producer/consumer exists; this check verifies broker process recovery only.
- All services ran in Compose project onecard-business-smoke-8ea3ac1843e7 with unique volumes removed after the run.
