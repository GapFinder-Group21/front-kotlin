package co.gapfinder.mobile.ui.nav

import co.gapfinder.mobile.foundation.SessionVault
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import co.gapfinder.mobile.screens.home.ChatPage
import co.gapfinder.mobile.screens.hangouts.HangoutComposerPage
import co.gapfinder.mobile.screens.hangouts.HangoutDetailPage
import co.gapfinder.mobile.screens.hangouts.MyHangoutsPage
import co.gapfinder.mobile.screens.hangouts.TableCompassPage
import co.gapfinder.mobile.screens.pairing.MyMatchesPage
import co.gapfinder.mobile.screens.home.HomeShell
import co.gapfinder.mobile.screens.home.RemindersPage
import co.gapfinder.mobile.screens.home.TimetableTab
import co.gapfinder.mobile.screens.home.WindowDetailPage
import co.gapfinder.mobile.screens.onboarding.CalendarImportPage
import co.gapfinder.mobile.screens.onboarding.CalendarLinkPage
import co.gapfinder.mobile.screens.onboarding.HobbyPickerPage
import co.gapfinder.mobile.screens.onboarding.LandingPage
import co.gapfinder.mobile.screens.onboarding.LocationGatePage
import co.gapfinder.mobile.screens.onboarding.SignInPage
import co.gapfinder.mobile.screens.onboarding.SignUpPage
import co.gapfinder.mobile.screens.onboarding.TimetableSetupPage
import co.gapfinder.mobile.screens.pairing.PairingCandidatePage
import co.gapfinder.mobile.screens.pairing.PairingConfirmedPage
import co.gapfinder.mobile.screens.pairing.PairingInvitePage
import co.gapfinder.mobile.screens.pairing.PairingPendingPage
import co.gapfinder.mobile.screens.pairing.PairingSearchPage
import co.gapfinder.mobile.screens.pairing.VisibilityPage
import co.gapfinder.mobile.ui.kit.BannerMode
import co.gapfinder.mobile.ui.kit.OfflineBanner
import co.gapfinder.mobile.ui.kit.rememberBannerMode


/**
 * Mantiene compuesta cada pantalla de la pila pero solo coloca (dibuja y recibe toques)
 * la de arriba, igual que las rutas apiladas de Flutter.
 */
private fun Modifier.keepAlive(visible: Boolean) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        if (visible) placeable.place(0, 0)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppStage() {
    // Con una sesión guardada se entra directo al inicio. Si el refresh token ya venció, HttpGateway borra la sesión
    // y vuelve a Landing, así que no hace falta validarlo aquí.
    StackNavigator.start(if (SessionVault.memberIdNow() != null) Destination.Home else Destination.Landing)
    val stack = StackNavigator.entries
    val banner = rememberBannerMode()

    BackHandler(enabled = StackNavigator.canGoBack) { StackNavigator.back() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Banner de conexión arriba de todas las pantallas
            OfflineBanner(banner)

            // Con el banner visible, él ya ocupa la barra de estado: las pantallas no la vuelven a sumar
            val insets = if (banner != BannerMode.Hidden) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier
            Box(Modifier.weight(1f).fillMaxWidth().then(insets)) {
                stack.forEachIndexed { index, entry ->
                    key(entry.key) {
                        Box(Modifier.fillMaxSize().keepAlive(index == stack.lastIndex)) {
                            Render(entry.destination)
                        }
                    }
                }
            }
        }
        ToastHost()
    }
}

@Composable
private fun Render(destination: Destination) {
    when (destination) {
        Destination.Landing -> LandingPage()
        Destination.SignUp -> SignUpPage()
        Destination.SignIn -> SignInPage()
        is Destination.LocationGate -> LocationGatePage(fromOnboarding = destination.fromOnboarding)
        Destination.Home -> HomeShell()
        Destination.HobbyPicker -> HobbyPickerPage()
        Destination.Timetable -> TimetableTab(isActive = true)
        Destination.TimetableSetup -> TimetableSetupPage(
            onNavigate = { route -> if (route == "manualSchedule") StackNavigator.swap(Destination.Home) },
        )
        Destination.CalendarImport -> CalendarImportPage()
        Destination.CalendarLink -> CalendarLinkPage()
        is Destination.PairingSearch -> PairingSearchPage(destination.memberId, destination.focus)
        is Destination.PairingCandidate -> PairingCandidatePage(
            memberId = destination.memberId,
            currentWindowId = destination.currentWindowId,
            prospect = destination.prospect,
        )
        is Destination.PairingPending -> PairingPendingPage(destination.pairingId, destination.requesterId, destination.candidate)
        is Destination.PairingConfirmed -> PairingConfirmedPage(
            pairingId = destination.pairingId,
            candidate = destination.candidate,
            suggested = destination.suggested,
            chosen = destination.chosen,
        )
        is Destination.PairingInvite -> PairingInvitePage(destination.pairingId)
        Destination.HangoutComposer -> HangoutComposerPage()
        Destination.MyHangouts -> MyHangoutsPage()
        is Destination.HangoutDetail -> HangoutDetailPage(destination.hangoutId)
        is Destination.TableCompass -> TableCompassPage(destination.title, destination.spot, destination.endsAt)
        Destination.MyMatches -> MyMatchesPage()
        Destination.Visibility -> VisibilityPage()
        is Destination.Chat -> ChatPage(friend = destination.friend)     
        is Destination.WindowDetail -> WindowDetailPage(destination.windowId)
        Destination.Reminders -> RemindersPage()
        is Destination.Unmapped -> Unit
    }
}
