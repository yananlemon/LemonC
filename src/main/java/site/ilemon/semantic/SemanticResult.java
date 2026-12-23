package site.ilemon.semantic;

import site.ilemon.ast.Ast;
import site.ilemon.source.SourceSpan;
import site.ilemon.typedast.TypedAst;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/** Result of the source-AST to Typed-AST semantic boundary. */
public final class SemanticResult {
    private final TypedAst.Program program;
    public static final class Diagnostic {
        public final String message;
        public final SourceSpan span;

        Diagnostic(String message, SourceSpan span) {
            this.message = message;
            this.span = span;
        }
    }

    private final List<Diagnostic> diagnostics;
    private final IdentityHashMap<Ast.Expr.Base, TypedAst.Expr> expressions;
    private final IdentityHashMap<Ast.Stmt.Base, TypedAst.Stmt> statements;

    SemanticResult(TypedAst.Program program, List<Diagnostic> diagnostics,
                   IdentityHashMap<Ast.Expr.Base, TypedAst.Expr> expressions,
                   IdentityHashMap<Ast.Stmt.Base, TypedAst.Stmt> statements) {
        this.program = Objects.requireNonNull(program, "program");
        this.diagnostics = java.util.Collections.unmodifiableList(new ArrayList<Diagnostic>(diagnostics));
        this.expressions = new IdentityHashMap<Ast.Expr.Base, TypedAst.Expr>(
                Objects.requireNonNull(expressions, "expressions"));
        this.statements = new IdentityHashMap<Ast.Stmt.Base, TypedAst.Stmt>(
                Objects.requireNonNull(statements, "statements"));
    }

    public boolean isSuccess() {
        return diagnostics.isEmpty();
    }

    public TypedAst.Program getProgram() {
        return program;
    }

    public List<Diagnostic> getLocatedDiagnostics() { return diagnostics; }

    public ArrayList<String> getDiagnostics() {
        ArrayList<String> messages = new ArrayList<String>();
        for (Diagnostic diagnostic : diagnostics) messages.add(diagnostic.message);
        return messages;
    }

    public ArrayList<Integer> getDiagnosticLines() {
        ArrayList<Integer> lines = new ArrayList<Integer>();
        for (Diagnostic diagnostic : diagnostics) lines.add(diagnostic.span.getStartLine());
        return lines;
    }

    public TypedAst.Expr getTypedExpression(Ast.Expr.Base source) {
        return expressions.get(source);
    }

    public TypedAst.Stmt getTypedStatement(Ast.Stmt.Base source) {
        return statements.get(source);
    }

    public TypedAst.Type getExpressionType(Ast.Expr.Base source) {
        TypedAst.Expr expression = expressions.get(source);
        return expression == null ? TypedAst.Type.ERROR : expression.getType();
    }
}
