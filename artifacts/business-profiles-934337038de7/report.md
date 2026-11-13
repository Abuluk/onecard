# Phase 1 Business Platform Profiles Smoke

- Target: 
- Profiles: business-messaging
- Required pinned images were already present on the target Docker engine.
- RocketMQ 5.3.1 nameserver and broker health: healthy.
- RocketMQ container IDs: nameserver 4e15bc202c6765e2c186acd968621192bf2fb3cf4a0965c3d2d0c34851548b2b; broker f222d0bf47116d90a2853aaa85e29f9198122931490d2c36feda90854404d1da
- Account outbox Java client published the same event twice and RocketMQ delivered both copies with the stable event ID; after a publisher failure, the persisted outbox event retried successfully to RocketMQ. The isolated Maven runner and repository build both use JDK 25.
- RocketMQ broker stop/start recovery: confirmed stopped, returned to healthy in 7s (180s bound); nameserver remained healthy.
- Broker stop/start verifies broker process recovery only; it does not test the account application's retry loop during broker downtime or a domain consumer's business deduplication.
- All services ran in Compose project onecard-business-smoke-934337038de7 with unique volumes removed after the run.
