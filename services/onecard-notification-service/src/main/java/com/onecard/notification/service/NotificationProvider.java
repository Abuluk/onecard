package com.onecard.notification.service;

import com.onecard.notification.api.dto.NotificationChannel;

public interface NotificationProvider {
    NotificationChannel channel();

    default String profileName() {
        return "fake";
    }

    NotificationProviderResult send(NotificationProviderRequest request);
}
