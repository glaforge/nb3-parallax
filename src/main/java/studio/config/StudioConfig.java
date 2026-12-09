package studio.config;

import io.micronaut.context.annotation.ConfigurationProperties;

/**
 * Configuration properties for Banana Parallax Studio.
 */
@ConfigurationProperties("studio")
public class StudioConfig {
    private String storageDir = "data/scenes";
    private double nsfwThreshold = 0.45;
    private double injectionThreshold = 0.45;

    public String getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(String storageDir) {
        this.storageDir = storageDir;
    }

    public double getNsfwThreshold() {
        return nsfwThreshold;
    }

    public void setNsfwThreshold(double nsfwThreshold) {
        this.nsfwThreshold = nsfwThreshold;
    }

    public double getInjectionThreshold() {
        return injectionThreshold;
    }

    public void setInjectionThreshold(double injectionThreshold) {
        this.injectionThreshold = injectionThreshold;
    }
}
