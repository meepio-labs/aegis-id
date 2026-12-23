package com.meepio.middleware.aegis.id.core.reconcile;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/**
 * CompositeReconciliationAlertListener 的异常隔离测试。
 *
 * <p>平台允许同一份对账报告同时进入日志、公司告警和自动止血链路。这个测试
 * 固化两个关键不变量：</p>
 * <ol>
 *   <li>一个监听器失败不能阻断后续监听器；</li>
 *   <li>所有监听器执行完后，第一个失败必须继续向上抛出，不能被静默吞掉。</li>
 * </ol>
 */
public class CompositeReconciliationAlertListenerTest {

    @Test
    public void shouldCallEveryListenerAndExposeRegistrationOrder() {
        RecordingListener first = new RecordingListener("first");
        RecordingListener second = new RecordingListener("second");
        CompositeReconciliationAlertListener composite =
                new CompositeReconciliationAlertListener(
                        Arrays.<ReconciliationAlertListener>asList(first, second));
        ReconciliationReport report = report(ReconciliationSeverity.WARN);

        composite.onReport(report);
        composite.onError("order", 3, new IllegalStateException("db unavailable"));

        assertEquals(1, first.reportCount);
        assertEquals(1, second.reportCount);
        assertEquals(1, first.errorCount);
        assertEquals(1, second.errorCount);
        assertEquals(Arrays.<ReconciliationAlertListener>asList(first, second),
                composite.getListeners());
    }

    @Test
    public void shouldContinueRemainingListenersWhenFirstListenerFails() {
        RuntimeException expected =
                new IllegalStateException("alert platform unavailable");
        RecordingListener first = new RecordingListener("first", expected);
        RecordingListener second = new RecordingListener("second");
        CompositeReconciliationAlertListener composite =
                new CompositeReconciliationAlertListener(
                        Arrays.<ReconciliationAlertListener>asList(first, second));
        ReconciliationReport report = report(ReconciliationSeverity.CRITICAL);

        try {
            composite.onReport(report);
            fail("the first listener failure must be rethrown");
        } catch (RuntimeException ex) {
            assertSame(expected, ex);
        }

        // 关键断言：告警平台失败时，自动冻结监听器仍然收到了 CRITICAL 报告。
        assertEquals(1, second.reportCount);
    }

    @Test
    public void shouldContinueRemainingListenersWhenErrorNotificationFails() {
        RuntimeException expected =
                new IllegalStateException("notification failure");
        RuntimeException source =
                new IllegalStateException("redis read timeout");
        RecordingListener first = new RecordingListener("first", expected);
        RecordingListener second = new RecordingListener("second");
        CompositeReconciliationAlertListener composite =
                new CompositeReconciliationAlertListener(
                        Arrays.<ReconciliationAlertListener>asList(first, second));

        try {
            composite.onError("order", 3, source);
            fail("the first listener failure must be rethrown");
        } catch (RuntimeException ex) {
            assertSame(expected, ex);
        }

        assertEquals(1, second.errorCount);
        assertSame(source, second.lastError);
    }

    @Test
    public void shouldRejectNullListenerAndNullReport() {
        try {
            new CompositeReconciliationAlertListener(
                    Collections.<ReconciliationAlertListener>singletonList(null));
            fail("null listener must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }

        CompositeReconciliationAlertListener composite =
                new CompositeReconciliationAlertListener(
                        Collections.<ReconciliationAlertListener>emptyList());
        try {
            composite.onReport(null);
            fail("null report must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    private static ReconciliationReport report(ReconciliationSeverity severity) {
        return new ReconciliationReport("order", 3, System.currentTimeMillis(),
                Collections.singletonList(new ReconciliationIssue(
                        "TEST_ISSUE", severity, "test issue", "expected", "observed")));
    }

    /** 可配置失败的监听器，用于验证异常隔离和调用顺序。 */
    private static final class RecordingListener
            implements ReconciliationAlertListener {
        private final String name;
        private final RuntimeException reportFailure;
        private final RuntimeException errorFailure;
        private int reportCount;
        private int errorCount;
        private RuntimeException lastError;

        private RecordingListener(String name) {
            this(name, null);
        }

        private RecordingListener(String name, RuntimeException failure) {
            this.name = name;
            this.reportFailure = failure;
            this.errorFailure = failure;
        }

        @Override
        public void onReport(ReconciliationReport report) {
            reportCount++;
            if (reportFailure != null) {
                throw reportFailure;
            }
        }

        @Override
        public void onError(String sceneId, int slotId, RuntimeException error) {
            errorCount++;
            lastError = error;
            if (errorFailure != null) {
                throw errorFailure;
            }
        }
    }
}
