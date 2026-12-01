

In Sprint 4 I brought Study Mode to the Kotlin app. The team already had
it in Flutter and in the backend.

While a study period is active, the backend hides the student from match
candidates and from nearby friends. The student can turn it on for a fixed
time, until the current gap ends, or hide a gap of the week in advance.

I also added BQ 18


## New view: Study Mode

The screen opens from the book icon in the Match tab header.

| Part of the screen | What it does |
|---|---|
| "I'm studying now" | Switch to start or stop studying right away. |
| For how long | 30 min, 1 h, or until the current gap ends. The last choice is saved. |
| Today's gaps / Later this week | Each gap can be hidden or shown again. |
| Your study periods | Active and scheduled periods, with a countdown and a Remove button. |

The Match tab also changed. While the student is studying, it shows a
banner and the search button says "Turn off study mode to look for a match".

## Feature strategies

| Strategy | How I used it |
|---|---|
| Local storage | Study periods are saved in Room (`study_periods`, schema version 6, migration 5 → 6). The selected duration is saved in `SharedPreferences`. |
| Eventual connectivity | Every change is saved first on the phone with a sync state (`PENDING` or `REMOVING`). Without connection, one `study.sync` action goes to the existing outbox and `OutboxWorker` sends it when the connection returns. |
| Idempotent retries | Each period has a `clientId` (UUID). If a retried POST was already stored, the backend answers 409 and the app links the period to the id the backend already has. |
| Caching | `StudyModeRepository` keeps an in-memory snapshot of the visible periods. It is valid until the nearest period ends, or 5 minutes, so the Match tab does not read Room each time. |
| Multithreading | JSON decoding and the study plan run on `Dispatchers.Default`. Room and HTTP run on `Dispatchers.IO`. A `Mutex` allows only one sync at a time, because the screen and the worker could push together. |

The study plan (`StudyPlanner`) sorts the periods, merges the ones that
overlap and crosses them with the gaps using two pointers. This is
covered by `StudyPlannerTest`.

## BQ 18 (Type 3)

**How do students turn on study mode: for 30 minutes, for 1 hour, until
the gap ends, or by hiding a gap of the week?**

It is Type 3 because it analyzes how a feature is used.



| File | Role |
|---|---|
| `StudyModeOptionRepository` | Native query over `study_periods` (and `gaps`). |
| `StudyModeOptionProjection` | Option and number of periods. |
| `StudyModeOptionsAnalyticsService` | Shares, most used option and decision. |
| `StudyModeOptionsAnalyticsController` | `GET /analytics/study-mode/by-option` (needs the JWT). |
| `StudyModeOptionDTO`, `StudyModeOptionsDTO` | Response. |
| `StudyModeOptionsAnalyticsServiceTest` | Unit tests of the service. |

Each period is classified with the data the app already sends:

| Option | Rule |
|---|---|
| 30 min / 1 h | No gap, and the period lasts 30 or 60 minutes. |
| Hide a gap | It has a gap and starts exactly when the gap starts. |
| Until the gap ends | It has a gap but starts later (when the student pressed the switch). |
| Other | Anything else. |

The decision: the default option of the app follows the most used one
(today it is 1 h), and an option used by less than 10 % is reviewed.



## Micro-optimization: countdown of the Study Mode screen

**Problem.** The screen shows a countdown that changes every second. The
simple way to do it is one clock for the whole page, updated every second.
Since every row receives that time, the whole page is composed again every
second: header, card, every gap row and every period row, plus the
filtering and sorting of the lists.

**Change.** The countdown has its own composable, `StudyCountdown`. It
keeps its own state, so only that `Text` changes every second. The page
only wakes up when something really changes (a period or a gap starts or
ends).


## Main components

| Component | Role |
|---|---|
| `domain/Study.kt` | `StudyPeriod`, `StudyDuration`, `StudyPlan` and `StudyPlanner`. |
| `data/local/StudyPeriodStorage.kt` | Room entity and DAO. |
| `data/local/StudyModeStore.kt` | Saved duration per user. |
| `data/StudyModeRepository.kt` | Cache, sync with the backend and outbox courier. |
| `screens/pairing/StudyModePage.kt` | Study Mode screen. |
| `ui/kit/StudyCountdown.kt` | Countdown that recomposes alone. |
| `PairingTab` | Book icon, study banner and blocked search while studying. |

## Integration notes

- `StudyModeRepository.registerCourier()` runs before `Outbox.attach()`,
  like the mobility courier from Sprint 3.
- Signing out clears the study cache, together with the other local data.
- The migration 5 → 6 only adds the new table, so the Sprint 3 data is kept.

