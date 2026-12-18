package com.freebyTech

import com.freebyTech.BuildConstants

class BuildInfo implements Serializable {
    String version
    String semanticVersion
    String tag
    String agentTag
    String registry

    private def steps
    private def script

    BuildInfo(steps, script) 
    { 
        this.steps = steps
        this.script = script
    }

    def determineBuildInfo(String versionPrefix, String repository, String image) {
        def date = new Date()
        def verDate = date.format('MMdd')
        if(verDate.getAt(0) == '0') {
            verDate = verDate.substring(1)
        }
        //if(!script.env.BRANCH_NAME?.trim() && (script.env.BRANCH_NAME.equalsIgnoreCase("master") || script.env.BRANCH_NAME.equalsIgnoreCase("develop")) {
        this.version = "${versionPrefix}.${script.env.BUILD_NUMBER}.${verDate}"
        this.semanticVersion = "${versionPrefix}.${script.env.BUILD_NUMBER}"
        //}  

        // Standard Docker Registry or custom docker registry?
        if(BuildConstants.DEFAULT_DOCKER_REGISTRY.equalsIgnoreCase(script.env.REGISTRY_URL)) 
        {
            steps.echo 'Publishing to standard docker registry.'
            this.tag = "${repository}/${image}:${this.version}"
            this.agentTag = "freebytech-pub/${script.env.AGENT_IMAGE}"
            this.registry = ''
        }
        else 
        {
            steps.echo "Publishing to registry ${script.env.REGISTRY_URL}"
            this.tag = "${script.env.REGISTRY_URL}/${repository}/${image}:${this.version}"
            this.agentTag = "${script.env.REGISTRY_URL}/freebytech-pub/${script.env.AGENT_IMAGE}"
            this.registry = "https://${script.env.REGISTRY_URL}"
        }        
    }

    def determineBuildInfoFromPassedVersion(String version, String repository, String image) {
        this.version = version;
        this.semanticVersion = version.substring(0, version.lastIndexOf("."));
        //}  

        // Standard Docker Registry or custom docker registry?
        if(BuildConstants.DEFAULT_DOCKER_REGISTRY.equalsIgnoreCase(script.env.REGISTRY_URL)) 
        {
            steps.echo 'Publishing to standard docker registry.'
            this.tag = "${repository}/${image}:${this.version}"
            this.agentTag = "freebytech-pub/${script.env.AGENT_IMAGE}"
            this.registry = ''
        }
        else 
        {
            steps.echo "Publishing to registry ${script.env.REGISTRY_URL}"
            this.tag = "${script.env.REGISTRY_URL}/${repository}/${image}:${this.version}"
            this.agentTag = "${script.env.REGISTRY_URL}/freebytech-pub/${script.env.AGENT_IMAGE}"
            this.registry = "https://${script.env.REGISTRY_URL}"
        }        
    }

    // Builds of different branches can start at the same time and read the same newest tag. The tag push is the one
    // step GitHub makes atomic (an existing tag is rejected), so it is how a build claims its version: when the push is
    // rejected, read the tags again and take the next number. Simultaneous builds get consecutive versions instead of
    // one of them failing after the other pushed the tag first (2026-12-18, tivBudget.ApiStack develop and main).
    def claimVersion(String versionPrefix, String repository, String image, int attempts = 5) {
        script.withCredentials([[$class: 'UsernamePasswordMultiBinding', credentialsId: script.env.PRIVATE_GIT_REPO_USER_ID, usernameVariable: 'GIT_USERNAME', passwordVariable: 'GIT_PASSWORD']]) {
            script.sh(script:"git config --global --add safe.directory ${script.pwd()}")
            script.sh(script:"git config --global user.email \"${script.env.GIT_USER_EMAIL}\"")
            script.sh(script:"git config --global user.name \"${script.env.GIT_USER_NAME}\"")
            def originUrl = this.getOriginUrl()
            script.sh(returnStdout: true, script: "git remote set-url origin ${this.getOriginWithUserUrl(originUrl)}")
            for (int attempt = 1; attempt <= attempts; attempt++) {
                script.sh(returnStdout: true, script: "git fetch origin --tags --force")
                this.versionFromNewestTag(versionPrefix, repository, image)
                steps.echo "Claiming version ${this.version} (attempt ${attempt} of ${attempts}) at ${originUrl}"
                script.sh(script:"git tag -a v${this.version} -m \"Version ${this.version}\"")
                def rc = script.sh(returnStatus: true, script: "git push origin v${this.version}")
                if (rc == 0) {
                    return
                }
                steps.echo "Version ${this.version} was taken by another build; trying the next one"
                script.sh(script:"git tag -d v${this.version}")
                script.sleep(time: attempt * 3, unit: 'SECONDS')
            }
            script.error("Could not claim a version after ${attempts} attempts")
        }
    }

    // The next version after the newest v<prefix>.* tag (by version, not by creation time), or the BUILD_NUMBER
    // version determineBuildInfo set when there is no tag yet.
    private def versionFromNewestTag(String versionPrefix, String repository, String image) {
        def lastVersion = script.sh(returnStdout: true, script: "git tag --sort=-v:refname -l 'v${versionPrefix}.*' | head -1").trim()
        if (lastVersion.length() == 0) {
            return
        }
        def lastPatchVersion = (lastVersion.substring(1).tokenize('.')[2].toInteger() + 1).toString()
        def verDate = new Date().format('MMdd')
        if(verDate.getAt(0) == '0') {
            verDate = verDate.substring(1)
        }
        this.version = "${versionPrefix}.${lastPatchVersion}.${verDate}"
        this.semanticVersion = "${versionPrefix}.${lastPatchVersion}"
        this.tag = "${script.env.REGISTRY_URL}/${repository}/${image}:${this.version}"
    }

    String getOriginUrl() {
        return script.scm.getUserRemoteConfigs()[0].getUrl()            
    }

    String getOriginWithUserUrl(String originUrl) {
        def defFixedPassword = script.env.GIT_PASSWORD.replaceAll("@", "%40")
        return originUrl.replace("https://", "https://${script.env.GIT_USERNAME}:${defFixedPassword}@")    
    }
                    
}