package jdiff;

import java.io.File;

/**
 * Core JDiff runner for comparing two XML API descriptions and generating an
 * HTML report.
 *
 * XML generation is performed by {@link ElementDoclet} on modern JDKs.
 */
public class JDiff {

    /**
     * Simple CLI for comparing two XML files.
     *
     * Usage:
     *   java jdiff.JDiff <old_xml> <new_xml>
     */
    public static void main(String[] args) {
        if (args.length == 1 &&
                ("-h".equals(args[0]) || "-help".equals(args[0]) || "?".equals(args[0]))) {
            showUsage();
            return;
        }
        if (args.length == 1 && "-version".equals(args[0])) {
            System.out.println("JDiff version: " + JDiff.version);
            return;
        }
        if (args.length != 2) {
            showUsage();
            System.exit(1);
        }

        File oldFile = new File(args[0]);
        File newFile = new File(args[1]);
        oldFileName = oldFile.getName();
        oldDirectory = oldFile.getParent();
        newFileName = newFile.getName();
        newDirectory = newFile.getParent();
        compareAPIs = true;

        if (HTMLReportGenerator.outputDir == null) {
            HTMLReportGenerator.outputDir = ".";
        }

        JDiff jd = new JDiff();
        boolean ok = jd.startGeneration();
        System.exit(ok ? 0 : 2);
    }

    /** Display usage information for JDiff. */
    public static void showUsage() {
        System.out.println("usage: java jdiff.JDiff <old_xml> <new_xml>");
        System.out.println("Both XML files should be in the JDiff api.xsd format.");
    }

    /** Compare two XML files and generate report output. */
    protected boolean startGeneration() {
        long startTime = System.currentTimeMillis();

        if (!compareAPIs) {
            System.out.println("Error: JDiff is configured to compare APIs only.");
            return false;
        }

        String tempOldFileName = oldFileName;
        if (oldDirectory != null) {
            tempOldFileName = oldDirectory;
            if (!tempOldFileName.endsWith(JDiff.DIR_SEP)) {
                tempOldFileName += JDiff.DIR_SEP;
            }
            tempOldFileName += oldFileName;
        }

        // Check the file for the old API exists
        File f = new File(tempOldFileName);
        if (!f.exists()) {
            System.out.println("Error: file '" + tempOldFileName + "' does not exist for the old API");
            return false;
        }

        String tempNewFileName = newFileName;
        if (newDirectory != null) {
            tempNewFileName = newDirectory;
            if (!tempNewFileName.endsWith(JDiff.DIR_SEP)) {
                tempNewFileName += JDiff.DIR_SEP;
            }
            tempNewFileName += newFileName;
        }

        // Check the file for the new API exists
        f = new File(tempNewFileName);
        if (!f.exists()) {
            System.out.println("Error: file '" + tempNewFileName + "' does not exist for the new API");
            return false;
        }

        // Read the file where the XML representing the old API is stored
        System.out.print("JDiff: reading the old API in from file '" + tempOldFileName + "'...");
        API oldAPI = XMLToAPI.readFile(tempOldFileName, false, oldFileName);

        // Read the file where the XML representing the new API is stored
        System.out.print("JDiff: reading the new API in from file '" + tempNewFileName + "'...");
        API newAPI = XMLToAPI.readFile(tempNewFileName, true, newFileName);

        // Compare the old and new APIs.
        APIComparator comp = new APIComparator();
        comp.compareAPIs(oldAPI, newAPI);

        // Read existing comments (may be null if no file exists).
        int suffix = oldFileName.lastIndexOf('.');
        String commentsFileName = "user_comments_for_" + oldFileName.substring(0, suffix);
        suffix = newFileName.lastIndexOf('.');
        commentsFileName += "_to_" + newFileName.substring(0, suffix) + ".xml";
        commentsFileName = commentsFileName.replace(' ', '_');
        if (HTMLReportGenerator.outputDir != null) {
            commentsFileName = HTMLReportGenerator.outputDir + DIR_SEP + commentsFileName;
        }
        System.out.println("JDiff: reading the comments in from file '" + commentsFileName + "'...");
        Comments existingComments = Comments.readFile(commentsFileName);
        if (existingComments == null) {
            System.out.println(" (the comments file will be created)");
        }

        // Generate an HTML report which summarises all the API differences.
        HTMLReportGenerator reporter = new HTMLReportGenerator();
        reporter.generate(comp, existingComments);

        // Emit messages about which comments are now unused and which are new.
        Comments newComments = reporter.getNewComments();
        Comments.noteDifferences(existingComments, newComments);

        // Write the new comments out to the same file, with unused comments commented out.
        System.out.println("JDiff: writing the comments out to file '" + commentsFileName + "'...");
        Comments.writeFile(commentsFileName, newComments);

        System.out.print("JDiff: finished (took " + (System.currentTimeMillis() - startTime) / 1000 + "s");
        System.out.println(").");
        return true;
    }

    /** The name of the file where the XML representing the old API is stored. */
    static String oldFileName = "old_java.xml";

    /** The name of the directory where the XML representing the old API is stored. */
    static String oldDirectory = null;

    /** The name of the file where the XML representing the new API is stored. */
    static String newFileName = "new_java.xml";

    /** The name of the directory where the XML representing the new API is stored. */
    static String newDirectory = null;

    /** If set, then read in two XML files and compare their APIs. */
    static boolean compareAPIs = false;

    /** The file separator for the local filesystem, forward or backward slash. */
    static String DIR_SEP = System.getProperty("file.separator");

    /** Details for where to find JDiff. */
    static final String jDiffLocation = "http://www.jdiff.org";

    /** A description for HTML META tags. */
    static final String jDiffDescription = "JDiff is a Javadoc doclet which generates an HTML report of all the packages, classes, constructors, methods, and fields which have been removed, added or changed in any way, including their documentation, when two APIs are compared.";

    /** Keywords for HTML META tags. */
    static final String jDiffKeywords = "diff, jdiff, javadiff, java diff, java difference, API difference, difference between two APIs, API diff, Javadoc, doclet";

    /** The current JDiff version. */
    static final String version = "1.1.1";

    /** The current JVM version. */
    static String javaVersion = System.getProperty("java.version");
}

