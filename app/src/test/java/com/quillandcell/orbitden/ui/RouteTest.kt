package com.quillandcell.orbitden.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteTest {
    @Test fun everyRouteSurvivesProcessDeath() {
        listOf(Route.Home, Route.Library, Route.Settings, Route.Licenses,
            Route.Player(7), Route.Player(8, external = true), Route.Player(9, resume = true))
            .forEach { assertEquals(it, Route.decode(it.encode())) }
    }

    @Test fun unknownFallsBackToHome() = assertEquals(Route.Home, Route.decode("something-old"))

    @Test fun oldLibraryRootStillRestores() = assertEquals(Route.Library, Route.decode("library"))
}
