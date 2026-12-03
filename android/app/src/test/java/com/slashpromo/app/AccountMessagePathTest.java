package com.slashpromo.app;

import org.junit.Test;
import static org.junit.Assert.*;

/** Notification inboxes use the same constrained transport as ordinary messages. */
public class AccountMessagePathTest {
    @Test public void everyInboxAndNotificationPaginationVariantCanReachTheService() {
        String[] suffixes = {"", "?sent=1", "?notifications=1", "?notifications=1&sent=1",
            "?before=123", "?before=123&sent=1", "?before=123&notifications=1",
            "?before=123&notifications=1&sent=1"};
        for (String suffix : suffixes)
            assertTrue(suffix, AccountClient.isAllowedMessagePath("/v1/messages" + suffix));
        assertTrue(AccountClient.isAllowedMessagePath("/v1/messages/01234567-89ab-cdef-0123-456789abcdef"));
        assertTrue(AccountClient.isAllowedMessagePath("/v1/messages/01234567-89ab-cdef-0123-456789abcdef?before=123"));
        assertTrue(AccountClient.isAllowedMessagePath("/v1/messages/members?q=Dr+Example%40example.test"));
        assertTrue(AccountClient.isAllowedMessagePath("/v1/messages/broadcast"));
    }

    @Test public void unexpectedQueriesAndRoutesStayBlocked() {
        String[] paths = {null, "", "https://example.test/v1/messages", "/v1/messages/../owner/summary",
            "/v1/messages?", "/v1/messages?notifications=0", "/v1/messages?notifications=true",
            "/v1/messages?notifications=1&owner=1", "/v1/messages?notifications=1&notifications=1",
            "/v1/messages?sent=1&notifications=1", "/v1/messages?before=-1",
            "/v1/messages?before=12345678901234567", "/v1/messages?before=1&sent=1&notifications=1",
            "/v1/messages?before=1&notifications=1&sent=2", "/v1/messages/members?q=",
            "/v1/messages/members?q=ab&notifications=1", "/v1/messages/broadcast?notifications=1",
            "/v1/messages/01234567-89ab-cdef-0123-456789abcdef?notifications=1"};
        for (String path : paths) assertFalse(String.valueOf(path), AccountClient.isAllowedMessagePath(path));
    }
}
