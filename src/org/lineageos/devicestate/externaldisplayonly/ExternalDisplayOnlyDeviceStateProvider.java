/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.devicestate.externaldisplayonly;

import static android.hardware.devicestate.DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED;
import static android.hardware.devicestate.DeviceState.PROPERTY_POWER_CONFIGURATION_TRIGGER_WAKE;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.devicestate.DeviceState;
import android.hardware.devicestate.DeviceStateManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Slog;
import android.view.Display;

import com.android.internal.annotations.GuardedBy;
import com.android.server.devicestate.DeviceStateProvider;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.HashSet;

/**
 * Enters {@link #STATE_EXTERNAL_PRIMARY} while an external display is connected, and returns to
 * {@link #STATE_HEADLESS} once no external display is left.
 *
 * <p>The state follows display presence rather than power state. A connected display that is off
 * keeps the device in {@link #STATE_EXTERNAL_PRIMARY}, so the layout and density do not change
 * when a display goes to standby. Switching to {@link #STATE_HEADLESS} is deferred until
 * DisplayManagerService has processed the removal, because {@code LogicalDisplayMapper} needs the
 * active docked state to promote the built-in display back to logical display 0 before display 0
 * goes away.
 *
 * <p>The provider does not enable external displays; the product has to do that. Otherwise they
 * never appear in {@link DisplayManager#getDisplays()}.
 */
final class ExternalDisplayOnlyDeviceStateProvider implements DeviceStateProvider,
        DisplayManager.DisplayListener {
    /** No external display in use; logical display 0 is the built-in display. */
    static final int STATE_HEADLESS = 0;

    /** An external display is in use and drives logical display 0. */
    static final int STATE_EXTERNAL_PRIMARY = 1;

    static final int STATE_INVALID = DeviceStateManager.INVALID_DEVICE_STATE_IDENTIFIER;

    private static final String TAG = "ExternalDisplayOnlyDeviceStateProvider";
    private static final String STATE_HEADLESS_NAME = "HEADLESS";
    private static final String STATE_EXTERNAL_PRIMARY_NAME = "EXTERNAL_PRIMARY";
    private static final String STATE_INVALID_NAME = "INVALID";

    /**
     * Delay between boot completion and the headless sleep request, so that late
     * boot-time activity cannot immediately undo it.
     */
    private static final long HEADLESS_SLEEP_BOOT_DELAY_MILLIS = 1000;

    /**
     * The states reported to {@code DeviceStateManagerService}.
     *
     * <p>{@link #STATE_HEADLESS} deliberately has no trigger-sleep property: leaving
     * {@link #STATE_EXTERNAL_PRIMARY} only means the external display went away, and the normal
     * power policy decides when to sleep. The boot-time sleep below covers a headless start.
     */
    private static final DeviceState[] SUPPORTED_STATES = new DeviceState[] {
            new DeviceState(new DeviceState.Configuration.Builder(
                    STATE_HEADLESS, STATE_HEADLESS_NAME).build()),
            new DeviceState(new DeviceState.Configuration.Builder(
                    STATE_EXTERNAL_PRIMARY, STATE_EXTERNAL_PRIMARY_NAME)
                    // The docked property selects LogicalDisplayMapper's external-default
                    // layout, which promotes the external display to logical display 0 and
                    // disables the built-in display.
                    .setPhysicalProperties(new HashSet<>(Arrays.asList(
                            PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED)))
                    // Entering this state wakes the device, so connecting an external
                    // display while the device is asleep brings it up as well.
                    .setSystemProperties(new HashSet<>(Arrays.asList(
                            PROPERTY_POWER_CONFIGURATION_TRIGGER_WAKE)))
                    .build()),
    };

    private final Object mLock = new Object();
    private final DisplayManager mDisplayManager;
    private final PowerManager mPowerManager;
    private final Handler mHandler;

    @GuardedBy("mLock")
    private Listener mListener;
    @GuardedBy("mLock")
    private int mLastReportedState = STATE_INVALID;

    ExternalDisplayOnlyDeviceStateProvider(Context context) {
        mDisplayManager = context.getSystemService(DisplayManager.class);
        mPowerManager = context.getSystemService(PowerManager.class);
        mHandler = new Handler(Looper.getMainLooper());
        mDisplayManager.registerDisplayListener(this, mHandler);
        context.registerReceiver(new BootCompletedReceiver(),
                new IntentFilter(Intent.ACTION_BOOT_COMPLETED),
                Context.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public void setListener(Listener listener) {
        synchronized (mLock) {
            if (mListener != null) {
                throw new IllegalStateException("Listener already set");
            }
            mListener = listener;
        }

        listener.onSupportedDeviceStatesChanged(SUPPORTED_STATES,
                SUPPORTED_DEVICE_STATES_CHANGED_INITIALIZED);
        refreshState();
    }

    @Override
    public void onSystemReady() {
        refreshState();
    }

    @Override
    public void onDisplayAdded(int displayId) {
        refreshState();
    }

    @Override
    public void onDisplayRemoved(int displayId) {
        refreshState();
    }

    @Override
    public void onDisplayChanged(int displayId) {
        refreshState();
    }

    /**
     * Puts the device to sleep after boot when no external display is present.
     *
     * <p>The system boots awake and, depending on the product's stay-awake policy,
     * the screen can stay on indefinitely. There is nothing to show without an
     * external display, and the initial device state cannot express that:
     * {@code LogicalDisplayMapper} applies the initial state before boot completion,
     * and its sleep-on-state rule ignores transitions from the invalid state. Sleep
     * once late boot activity has settled, checking display presence at that point
     * rather than when the broadcast arrives.
     */
    private final class BootCompletedReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            mHandler.postDelayed(ExternalDisplayOnlyDeviceStateProvider.this::sleepIfHeadless,
                    HEADLESS_SLEEP_BOOT_DELAY_MILLIS);
        }
    }

    /** Sleeps the device unless an external display is present. */
    private void sleepIfHeadless() {
        if (hasExternalDisplay()) {
            return;
        }
        Slog.i(TAG, "No external display after boot, going to sleep");
        mPowerManager.goToSleep(SystemClock.uptimeMillis(),
                PowerManager.GO_TO_SLEEP_REASON_APPLICATION, 0);
    }

    /**
     * Returns whether any external display is present, regardless of its power state.
     *
     * <p>Presence, not power, decides the state: a display can report {@link Display#STATE_OFF}
     * while it is still coming up, and waiting for it to turn on would make the state depend on
     * the display's power rather than on whether it is connected.
     */
    private boolean hasExternalDisplay() {
        for (Display display : mDisplayManager.getDisplays()) {
            if (display.getType() == Display.TYPE_EXTERNAL) {
                return true;
            }
        }
        return false;
    }

    /**
     * Recomputes the state from the currently connected displays and notifies the
     * listener if it changed.
     */
    private void refreshState() {
        final boolean hasExternal = hasExternalDisplay();

        final Listener listener;
        final int target;

        synchronized (mLock) {
            listener = mListener;
            if (listener == null) return;
            target = hasExternal ? STATE_EXTERNAL_PRIMARY : STATE_HEADLESS;
            if (target == mLastReportedState) return;
            mLastReportedState = target;
        }

        Slog.i(TAG, "Device state is now " + stateName(target));
        listener.onStateChanged(target);
    }

    private static String stateName(int state) {
        switch (state) {
            case STATE_HEADLESS:
                return STATE_HEADLESS_NAME;
            case STATE_EXTERNAL_PRIMARY:
                return STATE_EXTERNAL_PRIMARY_NAME;
            case STATE_INVALID:
                return STATE_INVALID_NAME;
            default:
                return String.valueOf(state);
        }
    }

    @Override
    public void dump(@NonNull PrintWriter writer, @Nullable String[] args) {
        final int lastReportedState;

        synchronized (mLock) {
            lastReportedState = mLastReportedState;
        }

        writer.println(TAG);
        writer.println("  mLastReportedState=" + stateName(lastReportedState));
        writer.println("  displays:");
        for (Display display : mDisplayManager.getDisplays()) {
            writer.println("    display " + display.getDisplayId()
                    + ": type=" + Display.typeToString(display.getType())
                    + " state=" + Display.stateToString(display.getState())
                    + " name=" + display.getName());
        }
    }
}
