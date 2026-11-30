@file:Suppress("DEPRECATION")

package co.gapfinder.mobile.ui.kit

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.PeopleOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.TableRestaurant
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Accessible
import androidx.compose.material.icons.rounded.AccessTimeFilled
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CoffeeMaker
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.EditCalendar
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PeopleOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TableBar
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Íconos usados en la app, con el mismo nombre que tenían en Flutter (Icons.xxx),
 * para que cada pantalla use exactamente el mismo glifo.
 */
object Glyphs {
    val arrowDropDown: ImageVector = Icons.Filled.ArrowDropDown
    val person: ImageVector = Icons.Filled.Person
    val personRounded: ImageVector = Icons.Rounded.Person
    val peopleOutline: ImageVector = Icons.Filled.PeopleOutline
    val peopleOutlineRounded: ImageVector = Icons.Rounded.PeopleOutline
    val peopleRounded: ImageVector = Icons.Rounded.People
    val locationOnRounded: ImageVector = Icons.Rounded.LocationOn
    val locationOnOutlined: ImageVector = Icons.Outlined.LocationOn
    val locationOffRounded: ImageVector = Icons.Rounded.LocationOff
    val locationCityRounded: ImageVector = Icons.Rounded.LocationCity
    val businessRounded: ImageVector = Icons.Rounded.Business
    val mapRounded: ImageVector = Icons.Rounded.Map
    val backIos: ImageVector = Icons.Rounded.ArrowBackIosNew
    val errorOutlineRounded: ImageVector = Icons.Rounded.ErrorOutline
    val circleOutlined: ImageVector = Icons.Outlined.Circle
    val chevronRightRounded: ImageVector = Icons.Rounded.ChevronRight
    val checkCircleRounded: ImageVector = Icons.Rounded.CheckCircle
    val cancelRounded: ImageVector = Icons.Rounded.Cancel
    val checkRounded: ImageVector = Icons.Rounded.Check
    val boltRounded: ImageVector = Icons.Rounded.Bolt
    val accessTime: ImageVector = Icons.Filled.AccessTime
    val accessTimeRounded: ImageVector = Icons.Rounded.AccessTime
    val accessTimeFilledRounded: ImageVector = Icons.Rounded.AccessTimeFilled
    val unfoldMoreRounded: ImageVector = Icons.Rounded.UnfoldMore
    val starRounded: ImageVector = Icons.Rounded.Star
    val phone: ImageVector = Icons.Filled.Phone
    val selfImprovementRounded: ImageVector = Icons.Rounded.SelfImprovement
    val rocketLaunchRounded: ImageVector = Icons.Rounded.RocketLaunch
    val infoOutlineRounded: ImageVector = Icons.Outlined.Info
    val lightbulbOutlined: ImageVector = Icons.Outlined.Lightbulb
    val lightbulbRounded: ImageVector = Icons.Rounded.Lightbulb
    val historyRounded: ImageVector = Icons.Rounded.History
    val editCalendarRounded: ImageVector = Icons.Rounded.EditCalendar
    val directionsWalkRounded: ImageVector = Icons.Rounded.DirectionsWalk
    val accessibleRounded: ImageVector = Icons.Rounded.Accessible
    val tuneRounded: ImageVector = Icons.Rounded.Tune
    val coffeeMakerRounded: ImageVector = Icons.Rounded.CoffeeMaker
    val tableRestaurantOutlined: ImageVector = Icons.Outlined.TableRestaurant
    val tableBarRounded: ImageVector = Icons.Rounded.TableBar
    val cloudOff: ImageVector = Icons.Filled.CloudOff
    val brightnessAutoRounded: ImageVector = Icons.Rounded.BrightnessAuto
    val lightModeRounded: ImageVector = Icons.Rounded.LightMode
    val darkModeRounded: ImageVector = Icons.Rounded.DarkMode
    val closeRounded: ImageVector = Icons.Rounded.Close
    val searchRounded: ImageVector = Icons.Rounded.Search
    val clearRounded: ImageVector = Icons.Rounded.Clear
    val calendarTodayRounded: ImageVector = Icons.Rounded.CalendarToday
    val calendarTodayOutlined: ImageVector = Icons.Outlined.CalendarToday
    val calendarMonthRounded: ImageVector = Icons.Rounded.CalendarMonth
    val addRounded: ImageVector = Icons.Rounded.Add
    val menuBookRounded: ImageVector = Icons.Rounded.MenuBook
    val timerRounded: ImageVector = Icons.Rounded.Timer
    val visibilityOffRounded: ImageVector = Icons.Rounded.VisibilityOff
    val removeCircleOutline: ImageVector = Icons.Filled.RemoveCircleOutline
    val addCircleOutline: ImageVector = Icons.Filled.AddCircleOutline
    val photoCameraRounded: ImageVector = Icons.Rounded.PhotoCamera
    val photoLibraryRounded: ImageVector = Icons.Rounded.PhotoLibrary
}
