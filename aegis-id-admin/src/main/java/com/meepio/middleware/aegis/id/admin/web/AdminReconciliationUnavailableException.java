package com.meepio.middleware.aegis.id.admin.web;

/** 当前应用没有装配可用的 SegmentReconciler。 */
public final class AdminReconciliationUnavailableException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public AdminReconciliationUnavailableException(String message) {
        super(message);
    }
}
