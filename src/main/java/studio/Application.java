package studio;

import io.micronaut.runtime.Micronaut;

/**
 * Micronaut 5 entrypoint for the Banana Parallax Studio application.
 */
public class Application {
    public static void main(String[] args) {
        Micronaut.run(Application.class, args);
    }
}
