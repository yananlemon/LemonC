package site.ilemon.codegen;

import site.ilemon.ast.Ast;
import site.ilemon.exception.CompilerException;
import site.ilemon.ir.AstToIrTranslator;
import site.ilemon.ir.IrProgram;
import site.ilemon.ir.IrToJvmTranslator;
import site.ilemon.ir.IrVerifier;
import site.ilemon.semantic.SemanticResult;
import site.ilemon.visitor.ISemanticVisitor;

import java.util.Objects;

/**
 * Compatibility entry point for callers using sourceProgram.accept(visitor).
 * All control flow is now built by the shared Typed-AST -> LemonIR backpatch translator.
 * Isolated source fragments cannot be compiled without their method/symbol context.
 */
public final class TranslatorVisitor implements ISemanticVisitor {
    private final SemanticResult semanticResult;
    public site.ilemon.codegen.ast.Ast.Program.ProgramSingle prog;

    public TranslatorVisitor(SemanticResult semanticResult) {
        this.semanticResult = Objects.requireNonNull(semanticResult, "semanticResult");
    }

    @Override
    public void visit(Ast.Program.Base source) {
        Objects.requireNonNull(source, "source");
        if (!semanticResult.isSuccess()) throw new CompilerException("Semantic errors prevent translation");
        IrProgram ir = new AstToIrTranslator().translate(semanticResult.getProgram());
        IrVerifier.verify(ir);
        prog = new IrToJvmTranslator(ir).translate();
    }

    private CompilerException fragmentUnsupported() {
        return new CompilerException("Translate the complete program with its SemanticResult");
    }

    @Override public void visit(Ast.Expr.Add obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.And obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Call obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.GT obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.LT obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.LTE obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.GTE obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.EQ obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.NEQ obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Id obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Div obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Mod obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Mul obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.IntLiteral obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.FloatLiteral obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.DoubleLiteral obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Sub obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Or obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.True obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.False obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Not obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.UnaryMinus obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.Str obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.ArrayAccess obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Expr.ArrayLength obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.If obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.Assign obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.VarDecl obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.Block obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.Printf obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.PrintLine obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.Return obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.While obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.For obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.Break obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.Continue obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.Call obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Stmt.ArrayAssign obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.MainClass.Base obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Method.MethodSingle obj) { throw fragmentUnsupported(); }
    @Override public void visit(Ast.Declare.Base obj) { throw fragmentUnsupported(); }
}
