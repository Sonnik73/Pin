// Синтаксический разбор исходников без сборки и запуска кода приложения.
// Используется компилятор Kotlin, включённый в дистрибутив Gradle проекта.
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles;
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment;
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer;
import org.jetbrains.kotlin.com.intellij.psi.*;
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.*;

class KotlinIndex {
    static final PrintWriter output = new PrintWriter(new BufferedWriter(
            new OutputStreamWriter(System.out, StandardCharsets.UTF_8)));

    // Номер файла следует порядку входного списка. В протоколе нет текстов строк приложения.
    static void emit(String... fields) {
        for (String value : fields) {
            if (value.indexOf('\t') >= 0 || value.indexOf('\n') >= 0)
                throw new IllegalArgumentException("Недопустимый разделитель в имени Kotlin");
        }
        output.println(String.join("\t", fields));
    }

    static void inspect(KtFile file, int index) {
        var doc = Objects.requireNonNull(file.getViewProvider().getDocument());
        emit("file", Integer.toString(index), file.getPackageFqName().asString());
        for (var error : PsiTreeUtil.findChildrenOfType(file, PsiErrorElement.class))
            emit("error", Integer.toString(1 + doc.getLineNumber(error.getTextOffset())));
        for (var imp : file.getImportDirectives()) {
            var name = imp.getImportedFqName();
            if (name != null) emit("import", name.asString(), imp.isAllUnder() ? "*" :
                    Objects.toString(imp.getAliasName(), name.shortName().asString()));
        }
        for (var decl : PsiTreeUtil.findChildrenOfType(file, KtNamedDeclaration.class)) {
            if (!(decl instanceof KtNamedFunction || decl instanceof KtClassOrObject ||
                  decl instanceof KtProperty || decl instanceof KtTypeAlias)) continue;
            if (decl.getFqName() == null || decl.getName() == null) continue;
            String scope = decl.hasModifier(KtTokens.PRIVATE_KEYWORD) ? "private"
                    : decl.getParent() instanceof KtFile ? "top" : "member";
            emit("decl", Integer.toString(1 + doc.getLineNumber(decl.getTextOffset())),
                    scope, decl instanceof KtProperty ? "property" : "symbol", decl.getFqName().asString());
        }
        // Вызов родительского конструктора в заголовке класса имеет отдельный тип узла.
        for (var base : PsiTreeUtil.findChildrenOfType(file, KtSuperTypeCallEntry.class)) {
            var ref = base.getCalleeExpression().getConstructorReferenceExpression();
            if (ref != null) emit("call", Integer.toString(1 + doc.getLineNumber(ref.getTextOffset())),
                    "", ref.getReferencedName());
        }
        for (var ref : PsiTreeUtil.findChildrenOfType(file, KtNameReferenceExpression.class)) {
            if (PsiTreeUtil.getParentOfType(ref, KtImportDirective.class, KtPackageDirective.class) != null)
                continue;
            boolean call = ref.getParent() instanceof KtCallExpression c && c.getCalleeExpression() == ref;
            PsiElement expr = call ? ref.getParent() : ref;
            String owner = "";
            if (expr.getParent() instanceof KtQualifiedExpression q && q.getSelectorExpression() == expr) {
                var receiver = q.getReceiverExpression();
                if (receiver instanceof KtQualifiedExpression qualified) receiver = qualified.getSelectorExpression();
                if (!(receiver instanceof KtNameReferenceExpression name)) continue;
                owner = name.getReferencedName();
                if (owner.isEmpty() || !Character.isUpperCase(owner.charAt(0))) continue;
                if (q.getReceiverExpression().getText().startsWith("com.sonnik.pin."))
                    owner = q.getReceiverExpression().getText();
            }
            emit(call ? "call" : "ref", Integer.toString(1 + doc.getLineNumber(ref.getTextOffset())),
                    owner, ref.getReferencedName());
        }
    }

    public static void main(String[] args) throws Exception {
        var lifetime = Disposer.newDisposable();
        try (var input = new DataInputStream(new BufferedInputStream(System.in))) {
            var env = KotlinCoreEnvironment.createForProduction(lifetime, new CompilerConfiguration(),
                    EnvironmentConfigFiles.JVM_CONFIG_FILES);
            var factory = new KtPsiFactory(env.getProject(), false);
            int count = input.readInt();
            for (int i = 0; i < count; i++) {
                byte[] source = new byte[input.readInt()];
                input.readFully(source);
                inspect(factory.createFile("Source" + i + ".kt", new String(source, StandardCharsets.UTF_8)), i);
            }
            output.flush();
            if (output.checkError()) throw new IOException("Не удалось записать индекс Kotlin");
        } finally {
            Disposer.dispose(lifetime);
        }
    }
}
