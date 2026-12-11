/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.devicestate.externaldisplayonly;

import android.annotation.NonNull;
import android.content.Context;

import com.android.server.devicestate.DeviceStatePolicy;

/**
 * Entry point for {@link ExternalDisplayOnlyDeviceStatePolicy}.
 *
 * <p>This class is referenced by name from the framework resource
 * {@code config_deviceSpecificDeviceStatePolicyProvider} and instantiated by
 * {@code DeviceStateManagerService} during system startup, so it must have a
 * public default constructor.
 */
public final class ExternalDisplayOnlyDeviceStatePolicyProvider
        implements DeviceStatePolicy.Provider {
    @Override
    public DeviceStatePolicy instantiate(@NonNull Context context) {
        return new ExternalDisplayOnlyDeviceStatePolicy(context);
    }
}
