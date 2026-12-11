# Device state policy for external display only

A device state policy for products whose built-in display has no purpose when an external
display is connected.

The policy reports `EXTERNAL_PRIMARY` when an external display is connected, which makes
`LogicalDisplayMapper` promote that display to logical display 0 and disable the built-in
display using its regular external-default (docked) layout. It reports `HEADLESS` once no
external display is left, and puts the device to sleep after boot when none is present.

The policy does not enable external displays: the product must do that, otherwise they never
appear in `DisplayManager.getDisplays()` and the state never changes.

## Integration

Set the product flag `WITH_EXTERNAL_DISPLAY_ONLY` before inheriting `vendor/lineage`:

```make
WITH_EXTERNAL_DISPLAY_ONLY := true
$(call inherit-product, vendor/lineage/config/common_full_tv.mk)
```

The flag installs the policy provider, points `config_deviceSpecificDeviceStatePolicyProvider`
to it, and sets `persist.sys.display.enable_on_connect.external=1` as required.

The built-in display is used as a fallback when there is no external display connected, and
typically requires tuning for best results (forced size if any, density, etc).
