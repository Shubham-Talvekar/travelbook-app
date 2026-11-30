pipeline {
  agent { label 'trusted-ci' }
  tools { maven 'Maven-3.9' }
  options { skipDefaultCheckout(); disableConcurrentBuilds(); timestamps(); buildDiscarder(logRotator(numToKeepStr: '15')) }
  environment { IMAGE_NAME = 'docker.io/shubhamtalvekar/travelbook-app'; DEPLOY_SERVER = '192.168.13.151' }
  stages {
    stage('Checkout') { steps { checkout scm; script { env.IMAGE_TAG = "${env.BRANCH_NAME.replaceAll(/[^a-zA-Z0-9_.-]/,'-')}-${env.BUILD_NUMBER}-${sh(script:'git rev-parse --short HEAD',returnStdout:true).trim()}" } } }
    stage('Gitleaks') { steps { sh 'gitleaks git --redact --exit-code 1 .' } }
    stage('Build and Test') { steps { sh 'mvn -B clean verify' }; post { always { junit 'target/surefire-reports/*.xml' } } }
    stage('SonarQube') { when { anyOf { branch 'develop'; branch 'staging'; branch 'main' } }; steps { withSonarQubeEnv('SonarQube') { sh 'mvn -B org.sonarsource.scanner.maven:sonar-maven-plugin:5.1.0.4751:sonar -Dsonar.projectKey=travelbook-$BRANCH_NAME' } } }
    stage('Quality Gate') { when { anyOf { branch 'develop'; branch 'staging'; branch 'main' } }; steps { timeout(time:10,unit:'MINUTES') { waitForQualityGate abortPipeline:true } } }
    stage('Build Image') { steps { sh 'docker build -t "$IMAGE_NAME:$IMAGE_TAG" .' } }
    stage('Trivy') { steps { sh 'trivy image --scanners vuln --severity HIGH,CRITICAL --exit-code 1 "$IMAGE_NAME:$IMAGE_TAG"' } }
    stage('Publish') { when { anyOf { branch 'develop'; branch 'staging'; branch 'main' } }; steps { withCredentials([usernamePassword(credentialsId:'dockerhub-credentials',usernameVariable:'DU',passwordVariable:'DP')]) { sh '''set -eu
export DOCKER_CONFIG=$(mktemp -d)
trap 'rm -rf "$DOCKER_CONFIG"' EXIT
printf '%s' "$DP" | docker login -u "$DU" --password-stdin
docker push "$IMAGE_NAME:$IMAGE_TAG"
''' } } }
    stage('Production Approval') { when { branch 'main' }; steps { timeout(time:30,unit:'MINUTES') { input message:'Deploy TravelBook to production?', submitter:'release-manager' } } }
    stage('Deploy') { when { anyOf { branch 'develop'; branch 'staging'; branch 'main' } }; steps { script { env.TARGET = [develop:'dev',staging:'staging',main:'prod'][env.BRANCH_NAME] }; withCredentials([usernamePassword(credentialsId:'server-credentials',usernameVariable:'SU',passwordVariable:'SP')]) { sh '''set -eu
export SSHPASS="$SP"
sshpass -e scp -o StrictHostKeyChecking=yes docker-compose.yml "$SU@$DEPLOY_SERVER:/opt/travelbook-$TARGET/"
sshpass -e ssh -o StrictHostKeyChecking=yes "$SU@$DEPLOY_SERVER" "bash -s -- '$TARGET' '$IMAGE_TAG'" <<'REMOTE'
set -eu
cd "/opt/travelbook-$1"
export IMAGE_TAG="$2"
PROJECT="travelbook-$1"
compose() { docker compose -p "$PROJECT" "$@"; }
compose config --quiet
compose pull
compose up -d
case "$1" in dev) PORT=9191;; staging) PORT=9192;; prod) PORT=9193;; esac
for i in $(seq 1 60); do
  if curl --noproxy '*' -fsS --max-time 5 "http://127.0.0.1:$PORT/actuator/health"; then
    exit 0
  fi
  sleep 5
done
compose logs --tail=50
exit 1
REMOTE
''' } } }
  }
  post { always { cleanWs() } }
}
