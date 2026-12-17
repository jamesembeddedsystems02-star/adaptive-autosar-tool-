package com.araconfig.core.gen;

import com.araconfig.core.model.Project;

import java.util.Map;
import java.util.Set;

/**
 * A generator plug-in. Generators are selected by id (CLI {@code -m}/{@code -x}),
 * receive the processes in the model scope and their own arguments
 * ({@code --generator-arg id:key=value}), and add files to {@code out}.
 */
public interface Generator {

    /** Stable id used on the command line, e.g. {@code cpp-api}. */
    String id();

    String description();

    /** Argument names this generator accepts, with their help text. */
    Map<String, String> arguments();

    /**
     * Adds generated files (relative path to content) to {@code out}.
     *
     * @param project   the validated model
     * @param processes names of the processes in scope
     * @param args      this generator's arguments (only keys from {@link #arguments()})
     * @param out       output map shared by all generators of one run
     */
    void generate(Project project, Set<String> processes, Map<String, String> args, Map<String, String> out);
}
