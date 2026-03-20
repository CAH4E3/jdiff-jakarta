package jdiff;

import jdk.javadoc.doclet.Doclet;
import jdk.javadoc.doclet.DocletEnvironment;
import jdk.javadoc.doclet.Reporter;

import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Minimal Doclet implementation for modern JDKs (9+)
 * that generates JDiff-compatible XML using the
 * jdk.javadoc.doclet API instead of com.sun.javadoc.*
 *
 * This is intended to allow running JDiff on Java 25+.
 */
public class ElementDoclet implements Doclet {

    private Reporter reporter;

    /** Output file name, matches the legacy default. */
    private String outputFileName = "new_java.xml";

    @Override
    public void init(Locale locale, Reporter reporter) {
        this.reporter = reporter;
    }

    @Override
    public String getName() {
        return "JDiff ElementDoclet";
    }

    @Override
    public Set<? extends Option> getSupportedOptions() {
        // For now we only support a single custom option:
        //   -Xjdoutput <file>
        // to choose the XML file name.
        Option outputOption = new Option() {
            @Override
            public int getArgumentCount() {
                return 1;
            }

            @Override
            public String getDescription() {
                return "JDiff: output XML file name (default: new_java.xml)";
            }

            @Override
            public Kind getKind() {
                return Kind.STANDARD;
            }

            @Override
            public List<String> getNames() {
                return java.util.Collections.singletonList("-Xjdoutput");
            }

            @Override
            public String getParameters() {
                return "<file>";
            }

            @Override
            public boolean process(String option, List<String> arguments) {
                if (!arguments.isEmpty()) {
                    outputFileName = arguments.get(0);
                    return true;
                }
                return false;
            }
        };
        return Collections.singleton(outputOption);
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latest();
    }

    @Override
    public boolean run(DocletEnvironment environment) {
        if (reporter != null) {
            reporter.print(Diagnostic.Kind.NOTE,
                    "JDiff: ElementDoclet running, writing XML to '" + outputFileName + "'");
        }

        File outFile = new File(outputFileName);
        try (PrintWriter out = new PrintWriter(new FileOutputStream(outFile))) {
            writeApi(environment, out);
        } catch (IOException e) {
            if (reporter != null) {
                reporter.print(Diagnostic.Kind.ERROR,
                        "JDiff: failed to write XML file '" + outFile.getAbsolutePath() +
                                "': " + e.getMessage());
            }
            return false;
        }

        return true;
    }

    private void writeApi(DocletEnvironment env, PrintWriter out) {
        out.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        out.print("<api name=\"");
        out.print(escape("Unknown API"));
        out.print("\" jdversion=\"");
        out.print(escape(JDiff.javaVersion));
        out.println("\">");

        // Javadoc specifies package elements when packages are passed on the
        // command line, so use included elements to collect actual types.
        Map<String, List<TypeElement>> typesByPackage = new LinkedHashMap<>();
        for (Element e : env.getIncludedElements()) {
            if (!e.getKind().isClass() && !e.getKind().isInterface()) {
                continue;
            }
            TypeElement type = (TypeElement) e;
            PackageElement pkg = (PackageElement) type.getEnclosingElement();
            String pkgName = pkg.isUnnamed() ? "" : pkg.getQualifiedName().toString();
            typesByPackage.computeIfAbsent(pkgName, k -> new ArrayList<>()).add(type);
        }

        List<String> packageNames = new ArrayList<>(typesByPackage.keySet());
        Collections.sort(packageNames);
        for (String pkgName : packageNames) {
            out.print("  <package name=\"");
            out.print(escape(pkgName));
            out.println("\">");

            List<TypeElement> types = typesByPackage.get(pkgName);
            types.sort(Comparator.comparing(t -> t.getQualifiedName().toString()));
            for (TypeElement type : types) {
                emitType(out, type);
            }

            out.println("  </package>");
        }

        out.println("</api>");
    }

    private void emitType(PrintWriter out, TypeElement type) {
        boolean isInterface = type.getKind() == ElementKind.INTERFACE;
        String elemName = isInterface ? "interface" : "class";

        out.print("    <");
        out.print(elemName);
        out.print(" name=\"");
        out.print(escape(type.getSimpleName().toString()));
        out.print("\"");

        TypeMirror superclass = type.getSuperclass();
        if (superclass != null && superclass.getKind() == TypeKind.DECLARED) {
            String superName = superclass.toString();
            if (!"java.lang.Object".equals(superName)) {
                out.print(" extends=\"");
                out.print(escape(superName));
                out.print("\"");
            }
        }

        Set<Modifier> mods = type.getModifiers();
        out.print(" abstract=\"");
        out.print(mods.contains(Modifier.ABSTRACT));
        out.print("\" static=\"");
        out.print(mods.contains(Modifier.STATIC));
        out.print("\" final=\"");
        out.print(mods.contains(Modifier.FINAL));
        out.print("\" deprecated=\"\"");
        out.print(" visibility=\"");
        out.print(visibilityOf(mods));
        out.println("\">");

        // Implemented interfaces
        type.getInterfaces().forEach(i -> {
            out.print("      <implements name=\"");
            out.print(escape(i.toString()));
            out.println("\"/>");
        });

        // Members: constructors, methods, fields
        for (Element member : type.getEnclosedElements()) {
            ElementKind kind = member.getKind();
            if (kind == ElementKind.CONSTRUCTOR) {
                emitConstructor(out, (ExecutableElement) member);
            } else if (kind == ElementKind.METHOD) {
                emitMethod(out, (ExecutableElement) member);
            } else if (kind == ElementKind.FIELD || kind == ElementKind.ENUM_CONSTANT) {
                emitField(out, (VariableElement) member);
            }
        }

        out.println("    </" + elemName + ">");
    }

    private void emitConstructor(PrintWriter out, ExecutableElement ctor) {
        Set<Modifier> mods = ctor.getModifiers();
        out.print("      <constructor name=\"");
        out.print(escape(ctor.getSimpleName().toString()));
        out.print("\" static=\"");
        out.print(mods.contains(Modifier.STATIC));
        out.print("\" final=\"");
        out.print(mods.contains(Modifier.FINAL));
        out.print("\" deprecated=\"\"");
        out.print(" visibility=\"");
        out.print(visibilityOf(mods));
        out.println("\">");
        ctor.getThrownTypes().forEach(t -> {
            out.print("        <exception name=\"");
            out.print(escape(t.toString()));
            out.print("\" type=\"");
            out.print(escape(t.toString()));
            out.println("\"/>");
        });
        out.println("      </constructor>");
    }

    private void emitMethod(PrintWriter out, ExecutableElement method) {
        Set<Modifier> mods = method.getModifiers();
        out.print("      <method name=\"");
        out.print(escape(method.getSimpleName().toString()));
        out.print("\" return=\"");
        out.print(escape(method.getReturnType().toString()));
        out.print("\" abstract=\"");
        out.print(mods.contains(Modifier.ABSTRACT));
        out.print("\" native=\"");
        out.print(mods.contains(Modifier.NATIVE));
        out.print("\" synchronized=\"");
        out.print(mods.contains(Modifier.SYNCHRONIZED));
        out.print("\" static=\"");
        out.print(mods.contains(Modifier.STATIC));
        out.print("\" final=\"");
        out.print(mods.contains(Modifier.FINAL));
        out.print("\" deprecated=\"\"");
        out.print(" visibility=\"");
        out.print(visibilityOf(mods));
        out.println("\">");

        method.getParameters().forEach(p -> {
            out.print("        <param name=\"");
            out.print(escape(p.getSimpleName().toString()));
            out.print("\" type=\"");
            out.print(escape(p.asType().toString()));
            out.println("\"/>");
        });

        method.getThrownTypes().forEach(t -> {
            out.print("        <exception name=\"");
            out.print(escape(t.toString()));
            out.print("\" type=\"");
            out.print(escape(t.toString()));
            out.println("\"/>");
        });

        out.println("      </method>");
    }

    private void emitField(PrintWriter out, VariableElement field) {
        Set<Modifier> mods = field.getModifiers();
        out.print("      <field name=\"");
        out.print(escape(field.getSimpleName().toString()));
        out.print("\" type=\"");
        out.print(escape(field.asType().toString()));
        out.print("\" transient=\"");
        out.print(mods.contains(Modifier.TRANSIENT));
        out.print("\" volatile=\"");
        out.print(mods.contains(Modifier.VOLATILE));
        out.print("\" value=\"\"");
        out.print(" static=\"");
        out.print(mods.contains(Modifier.STATIC));
        out.print("\" final=\"");
        out.print(mods.contains(Modifier.FINAL));
        out.print("\" deprecated=\"\"");
        out.print(" visibility=\"");
        out.print(visibilityOf(mods));
        out.println("\"/>");
    }

    private String visibilityOf(Set<Modifier> mods) {
        if (mods.contains(Modifier.PUBLIC)) {
            return "public";
        } else if (mods.contains(Modifier.PROTECTED)) {
            return "protected";
        } else if (mods.contains(Modifier.PRIVATE)) {
            return "private";
        } else {
            return "package";
        }
    }

    private String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}

