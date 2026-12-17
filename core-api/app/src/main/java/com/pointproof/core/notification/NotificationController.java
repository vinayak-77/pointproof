package com.pointproof.core.notification;

import com.pointproof.core.notification.NotificationService.Notification;
import com.pointproof.core.notification.NotificationService.Page;
import com.pointproof.core.security.CurrentUser;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** F8-S2: the signed-in user's inbox. Reading never marks read; only the two POSTs change anything. */
@RestController
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/api/v1/me/notifications")
    public Page page(@RequestParam(defaultValue = "0") int page) {
        return notifications.page(CurrentUser.id(), page);
    }

    @GetMapping("/api/v1/me/notifications/unread-count")
    public Map<String, Long> unread() {
        return Map.of("unread", notifications.unread(CurrentUser.id()));
    }

    @GetMapping("/api/v1/me/notifications/{id}")
    public Notification find(@PathVariable long id) {
        return notifications.find(CurrentUser.id(), id);
    }

    @PostMapping("/api/v1/me/notifications/{id}/read")
    public Notification read(@PathVariable long id) {
        return notifications.markRead(CurrentUser.id(), id);
    }

    @PostMapping("/api/v1/me/notifications/read-all")
    public Map<String, Integer> readAll() {
        return Map.of("marked", notifications.markAllRead(CurrentUser.id()));
    }
}
