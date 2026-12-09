
pipeline {

    agent { label 'trusted-ci' }

    options {
        skipDefaultCheckout(true)
        disableConcurrentBuilds()
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '15'))
    }

    environment {
        IMAGE_NAME = 'docker.io/shubhamtalvekar/travelbook-app'
        DEPLOY_SERVER = '192.168.13.151'
    }

    stages {

        stage('Checkout') {
            steps {
                deleteDir()
                checkout scm

                script {
                    def branchName = env.BRANCH_NAME.replaceAll('[^a-zA-Z0-9_.-]', '-')

                    def commitId = sh(
                        script: 'git rev-parse --short HEAD',
                        returnStdout: true
                    ).trim()

                    env.IMAGE_TAG = "${branchName}-${env.BUILD_NUMBER}-${commitId}"
                }

                sh 'mkdir -p reports'

                echo "Branch: ${env.BRANCH_NAME}"
                echo "Image: ${env.IMAGE_NAME}:${env.IMAGE_TAG}"
            }
        }

        stage('Gitleaks') {
            steps {
                sh '''
                    gitleaks git \
                        --redact \
                        --exit-code 1 \
                        --report-format json \
                        --report-path reports/gitleaks-report.json \
                        .
                '''
            }
        }

        stage('Build and Test') {
            steps {
                sh 'mvn -B clean verify'
            }

            post {
                always {
                    junit 'target/surefire-reports/*.xml'
                }
            }
        }

        stage('SonarQube') {
            when {
                anyOf {
                    branch 'develop'
                    branch 'staging'
                    branch 'main'
                }
            }

            steps {
                withSonarQubeEnv('SonarQube') {
                    sh '''
                        mvn -B \
                        org.sonarsource.scanner.maven:sonar-maven-plugin:sonar \
                        -Dsonar.projectKey=travelbook-$BRANCH_NAME
                    '''
                }
            }
        }

        stage('Quality Gate') {
            when {
                anyOf {
                    branch 'develop'
                    branch 'staging'
                    branch 'main'
                }
            }

            steps {
                timeout(time: 10, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
            }
        }

        stage('Build Image') {
            steps {
                sh '''
                    docker build --pull --no-cache \
                        --build-arg HTTP_PROXY="$HTTP_PROXY" \
                        --build-arg HTTPS_PROXY="$HTTPS_PROXY" \
                        --build-arg http_proxy="$http_proxy" \
                        --build-arg https_proxy="$https_proxy" \
                        -t "$IMAGE_NAME:$IMAGE_TAG" .
                '''
            }
        }

        stage('Trivy') {
            steps {
                sh '''
                    trivy image \
                        --scanners vuln \
                        --format json \
                        --output reports/trivy-report.json \
                        --exit-code 0 \
                        "$IMAGE_NAME:$IMAGE_TAG"

                    trivy image \
                        --scanners vuln \
                        --severity HIGH,CRITICAL \
                        --exit-code 1 \
                        "$IMAGE_NAME:$IMAGE_TAG"
                '''
            }
        }

        stage('Publish') {
            when {
                anyOf {
                    branch 'develop'
                    branch 'staging'
                    branch 'main'
                }
            }

            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'dockerhub-credentials',
                        usernameVariable: 'DU',
                        passwordVariable: 'DP'
                    )
                ]) {
                    sh '''
                        set -eu

                        export DOCKER_CONFIG=$(mktemp -d)
                        trap 'rm -rf "$DOCKER_CONFIG"' EXIT

                        printf '%s' "$DP" | docker login \
                            -u "$DU" --password-stdin

                        docker push "$IMAGE_NAME:$IMAGE_TAG"

                        docker logout
                    '''
                }
            }
        }

        stage('Production Approval') {
            when {
                branch 'main'
            }

            steps {
                timeout(time: 30, unit: 'MINUTES') {
                    input message: 'Deploy TravelBook to PROD?',
                          submitter: 'release-manager'
                }
            }
        }

        stage('Deploy and Health Check') {
            when {
                anyOf {
                    branch 'develop'
                    branch 'staging'
                    branch 'main'
                }
            }

            steps {
                script {
                    env.TARGET = [
                        develop: 'dev',
                        staging: 'staging',
                        main: 'prod'
                    ][env.BRANCH_NAME]
                }

                withCredentials([
                    usernamePassword(
                        credentialsId: 'server-credentials',
                        usernameVariable: 'SU',
                        passwordVariable: 'SP'
                    )
                ]) {
                    sh '''
                        set -eu

                        export SSHPASS="$SP"

                        sshpass -e scp \
                            -o StrictHostKeyChecking=yes \
                            docker-compose.yml \
                            "$SU@$DEPLOY_SERVER:/opt/travelbook-$TARGET/docker-compose.yml.incoming"

                        sshpass -e ssh \
                            -o StrictHostKeyChecking=yes \
                            "$SU@$DEPLOY_SERVER" \
                            "bash -s -- '$TARGET' '$IMAGE_TAG'" <<'REMOTE'

set -eu
umask 077

TARGET="$1"
NEW_TAG="$2"
PROJECT="travelbook-$TARGET"
APP_CONTAINER="$PROJECT-app-1"

cd "/opt/travelbook-$TARGET"

case "$TARGET" in
    dev) PORT=9191 ;;
    staging) PORT=9192 ;;
    prod) PORT=9193 ;;
    *) exit 1 ;;
esac

compose() {
    docker compose -p "$PROJECT" "$@"
}

health_check() {

    for i in $(seq 1 60); do

        RESPONSE=$(curl --noproxy '*' -fsS --max-time 5 \
            "http://127.0.0.1:$PORT/actuator/health" 2>/dev/null) || RESPONSE=""

        if printf '%s' "$RESPONSE" | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"'; then
            echo "$RESPONSE"
            echo "Application health check passed."
            return 0
        fi

        echo "Waiting for application health: attempt $i/60"
        sleep 5

    done

    return 1
}

save_image_tag() {

    TAG_TO_SAVE="$1"
    TEMP_ENV=$(mktemp .env.XXXXXX)

    if ! awk '!/^IMAGE_TAG=/' .env > "$TEMP_ENV"; then
        rm -f "$TEMP_ENV"
        return 1
    fi

    if ! printf 'IMAGE_TAG=%s\\n' "$TAG_TO_SAVE" >> "$TEMP_ENV"; then
        rm -f "$TEMP_ENV"
        return 1
    fi

    chmod 600 "$TEMP_ENV" || return 1
    mv -f "$TEMP_ENV" .env || return 1
}

echo "Deployment environment: $TARGET"
echo "New image tag: $NEW_TAG"

PREVIOUS_IMAGE=$(docker inspect \
    --format '{{.Config.Image}}' \
    "$APP_CONTAINER" 2>/dev/null) || PREVIOUS_IMAGE=""

PREVIOUS_TAG=""

if [ -n "$PREVIOUS_IMAGE" ]; then

    case "$PREVIOUS_IMAGE" in
        docker.io/shubhamtalvekar/travelbook-app:*)
            PREVIOUS_TAG="${PREVIOUS_IMAGE##*:}"
            ;;
        *)
            echo "Unexpected previous image: $PREVIOUS_IMAGE"
            exit 1
            ;;
    esac

    echo "Previous image: $PREVIOUS_IMAGE"
    echo "Verifying previous application health."

    if ! health_check; then
        echo "Existing application is unhealthy."
        echo "Deployment stopped: no verified rollback target."
        exit 1
    fi

else
    echo "No previous application container found."
fi

export IMAGE_TAG="$NEW_TAG"

echo "Validating incoming Compose configuration."

docker compose -p "$PROJECT" \
    -f docker-compose.yml.incoming config --quiet

if [ -f docker-compose.yml ]; then
    cp -p docker-compose.yml docker-compose.yml.previous
else
    rm -f docker-compose.yml.previous
fi

echo "Pulling new application image."

docker compose -p "$PROJECT" \
    -f docker-compose.yml.incoming pull app

mv docker-compose.yml.incoming docker-compose.yml

echo "Deploying new application."

deploy_application() {

    if [ -n "$PREVIOUS_TAG" ]; then
        compose up -d --no-deps --pull never app
    else
        compose up -d
    fi
}

if deploy_application && health_check; then

    if save_image_tag "$NEW_TAG"; then

        if [ -n "$PREVIOUS_TAG" ]; then
            printf '%s\\n' "$PREVIOUS_TAG" > previous-image-tag
        fi

        echo "Deployment successful."
        echo "Current image: $NEW_TAG"
        echo "Previous image: $PREVIOUS_TAG"

        exit 0
    fi

    echo "Failed to persist new deployment state."

fi

echo "New deployment failed."

compose logs --tail=50 app || true

if [ -z "$PREVIOUS_TAG" ]; then
    echo "No previous image available for rollback."
    exit 1
fi

echo "Starting automatic rollback."
echo "Restoring image: $PREVIOUS_TAG"

export IMAGE_TAG="$PREVIOUS_TAG"

if [ -f docker-compose.yml.previous ]; then
    cp -p docker-compose.yml.previous docker-compose.yml
fi

if compose up -d --no-deps --pull never app && health_check; then

    if save_image_tag "$PREVIOUS_TAG"; then
        echo "AUTOMATIC ROLLBACK SUCCESSFUL."
        echo "Application restored to: $PREVIOUS_TAG"
    else
        echo "Application restored, but state persistence failed."
    fi

else

    echo "AUTOMATIC ROLLBACK FAILED."
    compose logs --tail=50 app || true
    echo "Manual intervention required."

fi

# Mark the Jenkins build failed even if rollback succeeded.
exit 1

REMOTE
                    '''
                }
            }
        }
    }

    post {

        always {
            archiveArtifacts(
                artifacts: 'reports/*.json',
                allowEmptyArchive: true
            )

            echo 'Security report archiving completed.'
        }

        success {
            echo 'TravelBook pipeline completed successfully.'
        }

        failure {
            echo 'Pipeline failed. Review console and security reports.'
        }

        cleanup {
            deleteDir()
        }
    }
}

