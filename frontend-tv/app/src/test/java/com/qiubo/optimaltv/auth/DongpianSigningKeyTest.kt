package com.qiubo.optimaltv.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DongpianSigningKeyTest {
    private val signingKey = (0 until 64).joinToString("") { (it % 16).toString(16) }

    @Test
    fun signingKeyDoesNotDependOnTheMinifiedVariableName() {
        val runtime =
            """const Bo="$signingKey".trim()??"";const Ea="x-ai-movie-signature";"""

        assertEquals(signingKey, DongpianAuthClient.extractSigningKey(runtime))
    }

    @Test
    fun legacyVariableNameStillWorks() {
        val runtime = """const Jo = "$signingKey";"""

        assertEquals(signingKey, DongpianAuthClient.extractSigningKey(runtime))
    }

    @Test
    fun keyNearestTheSignatureHeaderWins() {
        val decoy = (0 until 64).joinToString("") { (15 - it % 16).toString(16) }
        val runtime =
            """const x="$decoy";const y="$signingKey";const Ea="x-ai-movie-signature";"""

        assertEquals(signingKey, DongpianAuthClient.extractSigningKey(runtime))
    }

    @Test
    fun nonSigningHashesAreIgnored() {
        val runtime = """const asset="0123456789abcdef";const Ea="x-ai-movie-signature";"""

        assertNull(DongpianAuthClient.extractSigningKey(runtime))
    }

    @Test
    fun routeTransportChunkIsPreferredAndSuppliesTheKey() {
        val mainPath = "/assets/main-DdR6qfqg.js"
        val home =
            """
            <script type="module" crossorigin src="$mainPath"></script>
            <link rel="modulepreload" crossorigin href="/assets/movie-card-runtime-SjROWPn0.js">
            <link rel="modulepreload" crossorigin href="/assets/route-transport-CR_9NkJK.js">
            """
        val mainScript =
            """import{a as b}from"./movie-card-runtime-SjROWPn0.js";import{w as s}from"./route-transport-CR_9NkJK.js";"""
        val legacyRuntime = """const card="movie-card";"""
        val routeTransport =
            """const L="x-ai-movie-signature",l="$signingKey".trim()??"";"""

        val groups = DongpianAuthClient.signingCandidateGroups(home, mainScript, mainPath)

        assertEquals(listOf("/assets/route-transport-CR_9NkJK.js"), groups.first())
        assertEquals(
            listOf(
                listOf("/assets/route-transport-CR_9NkJK.js"),
                listOf("/assets/movie-card-runtime-SjROWPn0.js"),
            ),
            groups,
        )
        assertEquals(signingKey, DongpianAuthClient.extractSigningKey(mainScript, legacyRuntime, routeTransport))
    }

    @Test
    fun legacyMovieCardRuntimeStillWorksWithoutRouteTransport() {
        val mainPath = "/assets/main-legacy.js"
        val home = """<script type="module" src="$mainPath"></script>"""
        val mainScript = """import"./movie-card-runtime-Old123.js";"""
        val legacyRuntime = """const Jo = "$signingKey";"""

        val groups = DongpianAuthClient.signingCandidateGroups(home, mainScript, mainPath)

        assertEquals(listOf(listOf("/assets/movie-card-runtime-Old123.js")), groups)
        assertEquals(signingKey, DongpianAuthClient.extractSigningKey(mainScript, legacyRuntime))
    }
}
