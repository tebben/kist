package io.github.tebben.kist.core.engine.eval

import java.io.File
import kotlin.system.exitProcess

/**
 * `just eval-compare before.tsv after.tsv`: prints the Markdown report of the second run with a before/after
 * section against the first. Both files come from `just eval` (saved under `eval-results/`).
 */
fun main(args: Array<String>) {
    if (args.size != 2) {
        System.err.println("Usage: eval-compare <before results.tsv> <after results.tsv>")
        exitProcess(2)
    }
    val (before, after) = args.map { path ->
        val file = File(path).let { if (it.isDirectory) File(it, "results.tsv") else it }
        if (!file.isFile) {
            System.err.println("Not found: $file")
            exitProcess(2)
        }
        AskEvalReport.parseTsv(file.readText())
    }
    print(AskEvalReport.toMarkdown(AskEvalReport.infoOf(after), after.results, before))
}
