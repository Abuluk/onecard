package com.onecard.notification.service;

import com.onecard.notification.api.dto.NotificationChannel;

public interface NotificationProvider {
    NotificationChannel channel();

    NotificationProviderResult send(NotificationProviderRequest request);
}
