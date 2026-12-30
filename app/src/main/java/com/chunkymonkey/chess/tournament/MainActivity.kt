package com.chunkymonkey.chess.tournament

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.chunkymonkey.chess.tournament.analytics.AppAnalytics
import com.chunkymonkey.chess.tournament.following.FollowingModel
import com.chunkymonkey.chess.tournament.following.TournamentLinks
import com.chunkymonkey.chess.tournament.ui.navigation.ChessTournamentNavGraph
import com.chunkymonkey.chess.tournament.ui.navigation.Routes
import com.chunkymonkey.chess.tournament.ui.theme.ChessTournamentTheme
import com.chunkymonkey.chess.tournament.viewmodel.BackupViewModel
import com.chunkymonkey.chess.tournament.viewmodel.PlayerViewModel
import com.chunkymonkey.chess.tournament.viewmodel.TournamentViewModel

class MainActivity : ComponentActivity() {

    private val following by lazy { ViewModelProvider(this)[FollowingModel::class.java] }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(Intent(intent.action))
        if (intent.action == Intent.ACTION_VIEW) {
            TournamentLinks.fromLink(intent.dataString.orEmpty())?.let(following::open)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Never pass external deep-link extras to the organizer NavController.
        val launch = intent
        intent = launch.cloneFilter().apply { data = null }
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && launch.action == Intent.ACTION_VIEW) {
            val code = TournamentLinks.fromLink(launch.dataString.orEmpty())
            if (code == null) {
                finish()
                return
            }
            following.open(code)
        }
        enableEdgeToEdge()

        val app = application as ChessTournamentApp
        val playerViewModel = ViewModelProvider(this)[PlayerViewModel::class.java]
        val tournamentViewModel = ViewModelProvider(this)[TournamentViewModel::class.java]
        val backupViewModel = ViewModelProvider(this)[BackupViewModel::class.java]

        setContent {
            ChessTournamentTheme(dynamicColor = false) {
                val navController = rememberNavController()
                LaunchedEffect(following.request) {
                    if (following.viewer != null) navController.popBackStack(Routes.HOME, false)
                }
                val analytics = app.analytics
                DisposableEffect(navController) {
                    val listener =
                        NavController.OnDestinationChangedListener { _, destination, _ ->
                            val screenName = AppAnalytics.screenNameForRoute(destination.route)
                            analytics.logScreenView(screenName)
                        }
                    navController.addOnDestinationChangedListener(listener)
                    onDispose {
                        navController.removeOnDestinationChangedListener(listener)
                    }
                }
                ChessTournamentNavGraph(
                    navController = navController,
                    playerViewModel = playerViewModel,
                    tournamentViewModel = tournamentViewModel,
                    backupViewModel = backupViewModel,
                    reviewPrompt = app.reviewPrompt,
                    following = following
                )
            }
        }
    }
}
