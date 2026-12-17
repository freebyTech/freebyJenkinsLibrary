/*
    Tells a Jenkinsfile whether any of the given paths changed since this branch's last successful build, so a
    repository holding several services can build and deploy only the ones that changed.

    Usage, inside the Jenkinsfile's node block:

        if(pathsChanged(['tiv-embed/', 'deploy/tiv-embed/', 'Jenkinsfile']))
        {
            embedBuildInfo = build(this, ...)
            ...deploy as usual
        }

    Paths are relative to the repository root; a folder path covers everything under it. Include the service's
    chart folder, and the Jenkinsfile if a change to it should rebuild everything.

    Answers true (build) whenever it cannot be sure nothing changed:
      - the build was started by hand ("Build Now"), so a manual run always builds every service;
      - the branch has no earlier successful build (its first build, or every build so far failed);
      - the earlier commit is no longer in the history (e.g. the branch was force-pushed).

    "Since the last successful build" rather than "since the last commit": a change that went into a failed build
    is still built next time, because the failed build never becomes the comparison point.

    It checks the code out in the current workspace (the Jenkinsfile's own node), separately from the build pods.
*/
Boolean call(List<String> paths)
{
    if(currentBuild.getBuildCauses('hudson.model.Cause$UserIdCause'))
    {
        echo "pathsChanged ${paths}: build started by hand, building."
        return true
    }

    def scmVars = checkout scm
    String previous = scmVars.GIT_PREVIOUS_SUCCESSFUL_COMMIT
    String current = scmVars.GIT_COMMIT

    if(!previous)
    {
        echo "pathsChanged ${paths}: no earlier successful build of ${env.BRANCH_NAME}, building."
        return true
    }

    if(sh(returnStatus: true, script: "git cat-file -e ${previous}^{commit}") != 0)
    {
        echo "pathsChanged ${paths}: last successful commit ${previous} is not in the history, building."
        return true
    }

    String quotedPaths = paths.collect { "'${it}'" }.join(' ')
    String changed = sh(returnStdout: true, script: "git diff --name-only ${previous} ${current} -- ${quotedPaths}").trim()

    if(changed)
    {
        echo "pathsChanged ${paths}: changed since ${previous.take(8)}:\n${changed}"
        return true
    }

    echo "pathsChanged ${paths}: nothing changed since ${previous.take(8)}, skipping."
    return false
}
