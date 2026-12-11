/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.devicestate.externaldisplayonly;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;

import com.android.server.devicestate.DeviceStatePolicy;
import com.android.server.devicestate.DeviceStateProvider;

import java.io.PrintWriter;

/**
 * Device state policy for products that disable their built-in display when an external
 * display is connected, and otherwise use it as a fallback that is turned off by default.
 *
 * <p>{@link ExternalDisplayOnlyDeviceStateProvider#STATE_HEADLESS} is the default, with
 * logical display 0 being the built-in display.
 * {@link ExternalDisplayOnlyDeviceStateProvider#STATE_EXTERNAL_PRIMARY} is entered once an
 * external display is connected. {@code LogicalDisplayMapper} then promotes that display to
 * logical display 0 and disables the built-in display using its regular external-default
 * (docked) layout.
 */
final class ExternalDisplayOnlyDeviceStatePolicy extends DeviceStatePolicy {
    private final ExternalDisplayOnlyDeviceStateProvider mProvider;

    ExternalDisplayOnlyDeviceStatePolicy(@NonNull Context context) {
        super(context);
        mProvider = new ExternalDisplayOnlyDeviceStateProvider(context);
    }

    @Override
    public DeviceStateProvider getDeviceStateProvider() {
        return mProvider;
    }

    @Override
    public void configureDeviceForState(int state, @NonNull Runnable onComplete) {
        // The display layout is derived entirely from the device state properties reported
        // by ExternalDisplayOnlyDeviceStateProvider, so there is nothing to configure.
        onComplete.run();
    }

    @Override
    public void dump(@NonNull PrintWriter writer, @Nullable String[] args) {
        mProvider.dump(writer, args);
    }
}
