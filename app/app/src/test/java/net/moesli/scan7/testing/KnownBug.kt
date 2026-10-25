package net.moesli.scan7.testing

import org.junit.AssumptionViolatedException
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A test that states the spec's expectation and currently fails because of an app bug
 * ([id] = the entry in docs/dev/TEST_FINDINGS.md, e.g. "MP-3"). With [KnownBugRule]:
 * - the test fails with an [AssertionError] as expected → reported as skipped ("KNOWN BUG MP-3: …"),
 *   the suite stays green (any other exception, e.g. a harness error, still fails the test);
 * - the test passes → it FAILS with "MP-3 seems fixed: remove @KnownBug", so a fix is noticed.
 * Remove the annotation together with the fix.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
annotation class KnownBug(val id: String)

class KnownBugRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement {
        val bug = description.getAnnotation(KnownBug::class.java) ?: description.testClass?.getAnnotation(KnownBug::class.java)
            ?: return base
        return object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } catch (e: AssumptionViolatedException) {
                    throw e
                } catch (e: AssertionError) {
                    System.err.println("KNOWN BUG ${bug.id} reproduced in ${description.displayName}: ${e.message}")
                    // One line per reproduced bug for the summaries (scripts/mp-tests.sh); the module dir is the cwd.
                    runCatching {
                        java.io.File("build/known-bugs.txt").appendText(
                            "${bug.id}\t${description.testClass?.simpleName}.${description.methodName}\t${e.message?.lineSequence()?.firstOrNull()}\n",
                        )
                    }
                    throw AssumptionViolatedException("KNOWN BUG ${bug.id}: ${e.message}", e)
                }
                throw AssertionError("${bug.id} seems fixed (${description.displayName} passes): remove @KnownBug and update docs/dev/TEST_FINDINGS.md")
            }
        }
    }
}
