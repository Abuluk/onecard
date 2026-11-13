# Phase 1 Business Platform Profiles Smoke

- Target: 
- Profiles: business-messaging
- Required pinned images were already present on the target Docker engine.
- RocketMQ 5.3.1 nameserver and broker health: healthy.
- RocketMQ container IDs: nameserver e5968c14c838104bf524994d9e0e2ea410dac8b90b8cf4a1609ab417086f4d68; broker 6894b8faff82b72d48bef0099d8309872678883a91ff54750856fa9d95065576
- RocketMQ broker stop/start recovery: confirmed stopped, returned to healthy in 7s (180s bound); nameserver remained healthy.
- No Phase 1 business producer/consumer exists; this check verifies broker process recovery only.
- All services ran in Compose project onecard-business-smoke-f27a012c792c with unique volumes removed after the run.
