package studio.config;

import io.micronaut.context.annotation.ConfigurationProperties;

/**
 * Configuration properties for Banana Parallax Studio.
 */
@ConfigurationProperties("studio")
public class StudioConfig {
    private String storageDir = "data/scenes";
    private String gcsBucket = "";
    private String gcsPrefix = "scenes";
    private String adminPassword = "";
    private double nsfwThreshold = 0.45;
    private double injectionThreshold = 0.45;

    public String getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(String storageDir) {
        this.storageDir = storageDir;
    }

    public String getGcsBucket() {
        return gcsBucket;
    }

    public void setGcsBucket(String gcsBucket) {
        this.gcsBucket = gcsBucket;
    }

    public String getGcsPrefix() {
        return gcsPrefix;
    }

    public void setGcsPrefix(String gcsPrefix) {
        this.gcsPrefix = gcsPrefix;
    }

    public String getAdminPassword() {
        return adminPassword;
    }

    public void setAdminPassword(String adminPassword) {
        this.adminPassword = adminPassword;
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
