package net.moesli.scan7.ui.e2e

/**
 * A scenario of the release test suite (androidTest `ui/e2e`, README there). It is left out of the
 * quick `connectedDebugAndroidTest` run (instrumentation argument `notAnnotation`, app/build.gradle.kts)
 * and runs with `-Pscan7.releaseTests=true` / `scripts/release-tests.sh`.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@java.lang.annotation.Inherited
annotation class ReleaseTest

/**
 * The scenario found an app bug that is listed in docs/dev/TEST_FINDINGS.md under [id]. The test
 * stays as it is (it describes what the rules / the spec expect) and keeps running in the release
 * suite: a failure is reported as "KNOWN BUG <id>: …"; once it passes, the log says the bug looks
 * fixed (then remove the annotation and close the finding).
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class KnownBug(val id: String, val note: String = "")
