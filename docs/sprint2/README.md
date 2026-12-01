

My contribution to Sprint 2 focused on adapting the app's appearance
to the surrounding light. I added automatic light and dark themes,
a manual theme selector, and local storage for the user's preference.


## Ambient light sensor

`AmbientLightMonitor` uses Android's `SensorManager` and
`Sensor.TYPE_LIGHT` to receive ambient light readings in lux.

The monitor converts those readings into a `ThemeMode` and exposes it
through a `StateFlow`. The theme controller observes this state to
decide which appearance to use.

The automatic mode follows these rules:

| Light level | Theme decision |
|---|---|
| Below 10 lux | Use dark mode. |
| Above 30 lux | Use light mode. |
| Between 10 and 30 lux, including both limits | Keep the current state. |

I used two thresholds instead of one to avoid repeated theme changes
when the light level fluctuates near a boundary. This behavior is
known as hysteresis.

The monitor ignores negative and NaN readings and only publishes a
new state when the theme mode changes.

Before a reading selects light or dark mode, the app follows the
system theme. The system theme is also the fallback when the light
sensor is unavailable or its listener cannot be registered.

Sensor listening follows the activity lifecycle:
`HostActivity.onResume()` starts the listener, and `onPause()` stops it.

## Manual theme selection

I added a theme selector to the Schedule header so users can choose
a fixed appearance instead of relying on the sensor.

| Option | Behavior |
|---|---|
| Automatic (light sensor) | Use the sensor state, with the system theme as a fallback. |
| Light | Keep the app in light mode. |
| Dark | Keep the app in dark mode. |

The manual choice takes priority over the sensor's state.

`ThemeSettings` saves the selected option in `SharedPreferences` and
loads it when the app starts again. The preference remains stored
locally and does not require a backend request.

## Components and design

I separated sensor handling, user preferences, and theme rendering
so the screens do not need to manage sensor events directly.

| Component | Responsibility |
|---|---|
| `AmbientLightMonitor` | Receive light readings and publish the automatic theme state. |
| `ThemeSettings` | Store and publish the user's selection. |
| `ThemeController` | Resolve the theme from the selection, sensor state, and system fallback. |
| `GapFinderTheme` | Apply the Material color scheme and the app's color palette. |
| `GapColors` and `LocalGapColors` | Define and provide the light and dark palettes. |
| `Palette` | Expose the active theme's colors to the screens. |
| `ThemeToggle` | Display the selection menu in Schedule. |

```mermaid
flowchart TD
    A[Android light sensor] --> B[AmbientLightMonitor]
    B --> C[StateFlow of ThemeMode]
    C --> D[ThemeController]

    E[ThemeToggle] --> F[ThemeSettings]
    F --> D
    G[System theme fallback] --> D

    D --> H[GapFinderTheme]
    H --> I[App screens]
```

The implementation follows an Observer-style approach. The monitor
receives sensor events and publishes state, while the Compose UI
observes that state.

This keeps the Android sensor API separate from the screens. It also
keeps the decision in one place: `ThemeController` combines the manual
preference, the sensor state, and the system fallback.

## Theme-aware colors

I added light and dark palettes and updated specific fixed colors
in Hangouts, Home, and Pairing components.

Backgrounds, surfaces, and text now use the active palette or the
corresponding `MaterialTheme.colorScheme` values in the modified
components. The Coral, Teal, and Sky accent colors remain the same
in both palettes.

These changes allow the affected components to respond to the
selected theme without defining their own theme-selection logic.

## Integration with the existing app

Some patches were based on an earlier version of the project.
I integrated the conflicting changes manually rather than replacing
the current files.

In `GapFinderApplication`, I kept the existing Coil image-loader
configuration and added initialization for `AmbientLightMonitor`
and `ThemeSettings`.

In `TimetableTab`, I added the selector to the header while preserving
the timetable-loading logic.

In `HangoutBits`, I updated the shared text and background colors
without removing the existing photo-related functions.

