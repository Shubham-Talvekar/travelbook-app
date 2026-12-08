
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
                    branch 'feature/code-quality-test'
                }
            }

            steps {
                script {

                    def projectKey = env.BRANCH_NAME == 'feature/code-quality-test' ?
                        'travelbook-quality-test' :
                        "travelbook-${env.BRANCH_NAME}"

                    withSonarQubeEnv('SonarQube') {
                        sh """
                            mvn -B \
                            org.sonarsource.scanner.maven:sonar-maven-plugin:sonar \
                            -Dsonar.projectKey=${projectKey}
                        """
                    }
                }
            }
        }

        stage('Quality Gate') {

            when {
                anyOf {
                    branch 'develop'
                    branch 'staging'
                    branch 'main'
                    branch 'feature/code-quality-test'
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

        stage('Deploy') {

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
                            "$SU@$DEPLOY_SERVER:/opt/travelbook-$TARGET/"

                        sshpass -e ssh \
                            -o StrictHostKeyChecking=yes \
                            "$SU@$DEPLOY_SERVER" \
                            "bash -s -- '$TARGET' '$IMAGE_TAG'" <<'REMOTE'
set -eu
cd "/opt/travelbook-$1"

export IMAGE_TAG="$2"

PROJECT="travelbook-$1"

compose() {
    docker compose -p "$PROJECT" "$@"
}

compose config --quiet
compose pull
compose up -d
REMOTE
                    '''
                }
            }
        }

        stage('Health Check') {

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
                        credentialsId: 'server-credentials',
                        usernameVariable: 'SU',
                        passwordVariable: 'SP'
                    )
                ]) {
                    sh '''
                        set -eu
                        export SSHPASS="$SP"

                        sshpass -e ssh \
                            -o StrictHostKeyChecking=yes \
                            "$SU@$DEPLOY_SERVER" \
                            "bash -s -- '$TARGET' '$IMAGE_TAG'" <<'REMOTE'
set -eu

cd "/opt/travelbook-$1"

export IMAGE_TAG="$2"

case "$1" in
    dev) PORT=9191 ;;
    staging) PORT=9192 ;;
    prod) PORT=9193 ;;
    *) exit 1 ;;
esac

for i in $(seq 1 60); do

    if curl --noproxy '*' -fsS --max-time 5 \
        "http://127.0.0.1:$PORT/actuator/health"; then

        echo ""
        echo "Application health check passed."
        exit 0

    fi

    sleep 5

done

docker compose -p "travelbook-$1" logs --tail=50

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

