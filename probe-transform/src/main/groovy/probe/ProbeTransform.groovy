package probe

import org.codehaus.groovy.ast.ASTNode
import org.codehaus.groovy.control.CompilePhase
import org.codehaus.groovy.control.SourceUnit
import org.codehaus.groovy.transform.ASTTransformation
import org.codehaus.groovy.transform.GroovyASTTransformation

/**
 * A global AST transformation (registered via META-INF/services) that runs during the
 * compilation of every project that has this jar on its compile classpath.
 *
 * For each compiled source file it appends one line to the log file named by the
 * {@code probe.log} system property, recording:
 *   - the PID of the (forked) Groovy compiler daemon JVM it is running in, and
 *   - the value of the {@code repro.marker} system property as observed at compile time.
 *
 * Both properties are supplied to the compiler fork by each consuming project via
 * {@code options.forkOptions.jvmArgumentProviders}. The point of the reproducer is that
 * {@code repro.marker} is set to a DIFFERENT value per project, yet a compiler daemon that
 * is reused across projects reports the value of whichever project first started it.
 */
@GroovyASTTransformation(phase = CompilePhase.CONVERSION)
class ProbeTransform implements ASTTransformation {

    @Override
    void visit(ASTNode[] nodes, SourceUnit source) {
        String logPath = System.getProperty('probe.log')
        if (logPath == null) {
            return
        }
        String marker = System.getProperty('repro.marker')
        long pid = ProcessHandle.current().pid()
        File logFile = new File(logPath)
        logFile.parentFile?.mkdirs()
        logFile.append("pid=${pid} compiling=${new File(source.name).name} repro.marker=${marker}\n")
    }
}
