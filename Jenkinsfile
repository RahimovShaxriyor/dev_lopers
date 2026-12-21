pipeline {
  agent { label 'docker' }
  options {
    timeout(time: 45, unit: 'MINUTES')
    timestamps()
    disableConcurrentBuilds()
    buildDiscarder(logRotator(numToKeepStr: '20'))
  }
  environment {
    REGISTRY = 'ghcr.io'
  }
  stages {
    stage('Checkout') {
      steps {
        checkout scm
        sh 'java -version'
        sh 'docker version'
      }
    }
    stage('Backend: Maven verify') {
      steps {
        sh 'chmod +x mvnw'
        sh './mvnw -B -ntp verify'
      }
      post {
        always {
          junit allowEmptyResults: true, testResults: '**/target/surefire-reports/TEST-*.xml'
          archiveArtifacts allowEmptyArchive: true, artifacts: '**/target/site/jacoco/**'
        }
      }
    }
    stage('Frontend checks') {
      steps {
        dir('frontend') {
          sh 'npm ci'
          sh 'npm run lint'
          sh 'npm run typecheck'
          sh 'npm test'
          sh 'npm run build'
        }
      }
    }
    stage('Compose validation') {
      steps {
        sh '''
          cp .env.example .env
          while IFS='=' read -r key value; do
            case "$value" in
              change-me*) sed -i "s|^$key=.*|$key=jenkins-ci-$BUILD_NUMBER-$key|" .env ;;
            esac
          done < .env.example
          docker compose config -q
          docker compose --profile tls config -q
          docker compose --profile legacy config -q
        '''
      }
    }
    stage('Build and scan API image') {
      steps {
        script {
          env.IMAGE_TAG = "sha-" + env.GIT_COMMIT.take(7)
          env.LOCAL_IMAGE = "devlopers/api-gateway:" + env.GIT_COMMIT.take(7)
        }
        sh 'docker build -f api-gateway/Dockerfile -t "$LOCAL_IMAGE" .'
        sh 'docker save "$LOCAL_IMAGE" -o image.tar'
        sh '''
          docker run --rm -v "$WORKSPACE:/work" aquasec/trivy:0.58.2 image \
            --input /work/image.tar \
            --severity HIGH,CRITICAL --ignore-unfixed --exit-code 1
        '''
        archiveArtifacts artifacts: 'image.tar', fingerprint: true
      }
    }
    stage('Push image to GHCR') {
      when { branch 'main' }
      steps {
        withCredentials([usernamePassword(credentialsId: 'ghcr', usernameVariable: 'GHCR_USR', passwordVariable: 'GHCR_PSW')]) {
          sh '''
            set +x
            OWNER=$(printf '%s' "$GHCR_USR" | tr '[:upper:]' '[:lower:]')
            IMAGE="$REGISTRY/$OWNER/dev_lopers-api-gateway:$IMAGE_TAG"
            printf '%s' "$GHCR_PSW" | docker login "$REGISTRY" -u "$GHCR_USR" --password-stdin
            docker tag "$LOCAL_IMAGE" "$IMAGE"
            docker push "$IMAGE" | tee push.log
            DIGEST=$(grep -oE 'digest: sha256:[0-9a-f]+' push.log | tail -1 | cut -d' ' -f2)
            test -n "$DIGEST"
            printf '%s@%s\n' "${IMAGE%:*}" "$DIGEST" | tee pushed-image.txt
            docker logout "$REGISTRY"
          '''
          archiveArtifacts artifacts: 'pushed-image.txt', fingerprint: true
        }
      }
    }
  }
  post {
    always {
      sh 'docker image prune -f || true'
      deleteDir()
    }
  }
}
