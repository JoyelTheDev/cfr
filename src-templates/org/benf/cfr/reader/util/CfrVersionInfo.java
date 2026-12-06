package org.benf.cfr.reader.util;

/**
 * Provides information about the JFR build.
 *
 * <p>The information in this class is automatically generated when the project
 * is built.
 */
public class CfrVersionInfo {
    private CfrVersionInfo() {}

    /** Project name */
    public static final String PROJECT_NAME = "JFR";

    /** JFR version */
    public static final String VERSION = "${project.version}";

    /** CI build number (falls back to "dev" when not passed via -Dbuild.number) */
    public static final String BUILD_NUMBER = "${build.number}";

    /** Are we a snapshot? */
    public static final boolean SNAPSHOT = CfrVersionInfo.VERSION.contains("SNAPSHOT");

    /**
     * Abbreviated Git commit hash of the commit representing this state
     * of the project.
     */
    public static final String GIT_COMMIT_ABBREVIATED = "${git.commit.id.abbrev}";

    /**
     * Whether the working tree contained not yet committed changes when
     * the project was built.
     *
     * <p>This information can be useful for error reports to find out
     * if changes have been made.
     */
    public static final boolean GIT_IS_DIRTY = "${git.dirty}".equals("true");

    private static final boolean HAS_BUILD_NUMBER =
            !BUILD_NUMBER.isEmpty()
                    && BUILD_NUMBER.charAt(0) != '$'
                    && !"dev".equals(BUILD_NUMBER);

    /** String consisting of JFR version, build number, and Git commit hash */
    public static final String VERSION_INFO =
            VERSION
                    + (HAS_BUILD_NUMBER ? " build #" + BUILD_NUMBER : "")
                    + (SNAPSHOT
                            ? " (" + GIT_COMMIT_ABBREVIATED + (GIT_IS_DIRTY ? "-dirty" : "") + ")"
                            : "");
}
