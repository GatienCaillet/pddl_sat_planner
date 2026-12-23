package org.openjdk.jol.info;

/**
 * Empty replacement of the JOL class used by PDDL4J to measure its memory, only
 * loaded by benchmark.py. The original one runs after the search, is not counted in
 * the runtime, and takes up to several minutes when A* has created many nodes. The
 * memory is not one of our metrics.
 */
public class GraphLayout {

    /**
     * Does not measure anything.
     *
     * @param roots the objects to measure.
     * @return an empty layout.
     */
    public static GraphLayout parseInstance(Object... roots) {
        return new GraphLayout();
    }

    /**
     * Returns the size of the objects.
     *
     * @return always 0.
     */
    public long totalSize() {
        return 0;
    }
}
