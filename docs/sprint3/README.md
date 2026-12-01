
My contribution to Sprint 3 covered three areas: shared caching,
mobility preferences for BQ14, and deferred synchronization when
the connection is unavailable.

I integrated these changes into the existing Android app, keeping
the light sensor and theme selector from Sprint 2. I also preserved
the existing timetable loading, photo support, and local database
migrations.

## Shared caching

The project already had caching for some repository calls. I connected
the affected repositories to `SharedCache` and added explicit refresh,
invalidation, and access to the last cached result.

The cache uses different expiration times depending on the data:

| Data | TTL | Capacity |
|---|---|---|
| Campus buildings | 12 hours | One complete list |
| Interests | 6 hours | One complete list |
| Recommendations | 3 minutes | Eight user entries |

`TtlCache` combines an LRU cache with expiration based on elapsed time.
This avoids relying on the phone's wall clock to determine whether
an entry is still fresh.

Normal requests reuse a fresh entry. Passing `force = true` requests
a new result instead. Creating, editing, or deleting a catalog entry
clears the corresponding cache.

Expired entries remain available through `peek()`. This gives callers
access to the last value and its saved time, but it does not silently
turn a failed network request into a successful one.

These caches are held in memory. They are separate from the data
stored in Room and do not survive process termination.

## Image caching

I moved the app-wide Coil configuration into `ImageCaching` and kept
`GapFinderApplication` as the `ImageLoaderFactory`.

The configuration uses:

- A memory-cache limit of 20%.
- A disk-cache limit of 100 MB in `cacheDir/image_cache`.
- The shared HTTP client configuration.
- An interceptor that adds the session token to image requests
  targeting the backend host when no Authorization header is present.

The image loader is configured to reuse disk-cached images without
requiring cache headers from the server. Cached files can still be
removed by Android when it needs storage space.

I connected the shared photo component to the hangout detail,
discovery cards, and recommendation cards. It resolves relative
backend paths and absolute URLs, and does not occupy space when
there is no usable URL.

The project already stored `photoUrl` in Room. I preserved that
implementation and added `imageUrl` as a fallback when decoding
the backend response.

## Mobility preferences — BQ14

I added a mobility-preference screen that can be opened from the
recommendations header and the mobility notice on the map.

The user can set:

- A maximum walking distance in meters.
- A preference for ground-floor locations.

Both settings are optional. Without either restriction, the preference
does not apply a mobility filter.

`MobilityStore` keeps the settings locally in private
`SharedPreferences`, using keys associated with the user ID. It also
exposes changes through a `StateFlow` so the screens can update when
the preference changes.

`MobilityFilter` prepares the filtering context used by the map and
recommendations. The screens apply it to the displayed lists and
show `MobilityNote` with the active preference, the number of hidden
items, and the distance-availability status.

The recommendations request also includes `maxWalkMeters` and
`groundFloorOnly` when those restrictions are active. This sends
the preference to the backend; server-side filtering depends on
the backend implementation.

## Keeping the floor locally

I added the nullable `floor` field to `Hangout` and `MyHangoutEntity`,
and connected it to the save and restore conversions in `LocalStore`.

The field is also decoded from the backend response. A missing floor
stays `null` instead of being assigned a default floor.

Room now uses schema version 5. I added a migration from version 4
to 5 that creates the `floor INTEGER` column in `my_hangouts`.

The existing migration from version 3 to 4, which adds `photoUrl`,
remains registered. This provides migration paths from versions 3
and 4 to the current schema without recreating the database for
those upgrades.

## Suggestion tracking

I connected the recommendation list and the join action to
`SuggestionLog`.

The recommendations screen passes the displayed, filtered hangouts
to the suggestion logger. The detail screen checks whether a hangout
was previously suggested before recording its acceptance.

If a join request is queued while offline, the acceptance event
represents the user's action or intent. It does not mean that the
backend has already confirmed participation.

## Deferred synchronization

Saving a mobility preference writes it locally first and invalidates
the user's cached recommendations. The app then attempts to send
the preference to the backend.

When that attempt returns `Delivery.Retry`, `MobilityRepository`
adds a `mobility.sync` action to the existing outbox.

The queued payload contains the user ID. When the outbox processes
the action, the handler reads the current local preference rather
than sending a copy captured at the time of the original edit.

`MobilityRepository.registerCourier()` runs before `Outbox.attach()`,
so the handler is registered before the queue starts processing.

The preference screen also shows messages for offline use and
pending synchronization. Local saving and backend confirmation
remain separate states.

## Integration decisions

I adapted the patches where they conflicted with the current project
instead of replacing complete files.

The main decisions were:

- Keep the sensor, theme settings, and shared image loader initialized.
- Preserve `HomeWarmup` for the initial recommendation load.
- Refresh recommendations after preference changes.
- Keep filtering and display logic separate from stored hangout data.
- Preserve existing photos instead of adding duplicate images.
- Register explicit Room migrations for the schema changes.
- Clear mobility preferences and suggestion-session state on logout,
  together with the existing local-data and cache cleanup.

## Main components

| Component | Role |
|---|---|
| `SharedCache` and `TtlCache` | Shared in-memory caching, expiration, and invalidation. |
| `ImageCaching` and `HangoutPhoto` | Shared image loading and photo presentation. |
| `MobilityPreference` and `MobilityStore` | Preference model and local persistence. |
| `MobilityRepository` | Backend requests and queued preference synchronization. |
| `MobilityFilter` | Filtering context for the displayed hangouts. |
| `MobilityPreferencePage` and `MobilityNote` | Preference editing and filter information. |
| `SuggestionLog` | Connection between displayed suggestions and acceptance actions. |
| Existing outbox | Processing actions that need to be retried. |

