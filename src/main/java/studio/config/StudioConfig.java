/*
 * Copyright 2026 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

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
    private String decisionModel = "gemini-decision-2";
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

    public String getDecisionModel() {
        return decisionModel;
    }

    public void setDecisionModel(String decisionModel) {
        this.decisionModel = decisionModel;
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
