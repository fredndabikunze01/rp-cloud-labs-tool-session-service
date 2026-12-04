param(
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^rp-cloud-tool-session-api:[A-Za-z0-9._-]+$')]
    [string]$Image,

    [string]$Context = 'rp-cloud-activity9',
    [string]$Namespace = 'rp-cloud'
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($env:K8S_POSTGRES_PASSWORD)) {
    throw 'Set K8S_POSTGRES_PASSWORD before deploying.'
}

$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$migrationPath = Join-Path $repositoryRoot 'db\migration'
$apiManifest = Join-Path $repositoryRoot 'k8s\06-api.yaml'
$renderedApiManifest = Join-Path ([System.IO.Path]::GetTempPath()) "rp-cloud-api-$PID.yaml"

Push-Location $repositoryRoot
try {
    & kubectl "--context=$Context" apply -f 'k8s\00-namespace.yaml'
    if ($LASTEXITCODE -ne 0) { throw 'Failed to create the Kubernetes namespace.' }

    $secretYaml = & kubectl "--context=$Context" create secret generic rp-cloud-secrets `
        "--namespace=$Namespace" `
        '--from-literal=POSTGRES_USER=rp_user' `
        "--from-literal=POSTGRES_PASSWORD=$env:K8S_POSTGRES_PASSWORD" `
        --dry-run=client -o yaml
    if ($LASTEXITCODE -ne 0) { throw 'Failed to prepare the database Secret.' }
    $secretYaml | & kubectl "--context=$Context" apply -f -
    if ($LASTEXITCODE -ne 0) { throw 'Failed to apply the database Secret.' }

    & kubectl "--context=$Context" apply -f 'k8s\01-configmap.yaml'
    if ($LASTEXITCODE -ne 0) { throw 'Failed to apply the application ConfigMap.' }

    $migrationYaml = & kubectl "--context=$Context" create configmap rp-cloud-migrations `
        "--namespace=$Namespace" `
        "--from-file=$migrationPath" `
        --dry-run=client -o yaml
    if ($LASTEXITCODE -ne 0) { throw 'Failed to prepare the migration ConfigMap.' }
    $migrationYaml | & kubectl "--context=$Context" apply -f -
    if ($LASTEXITCODE -ne 0) { throw 'Failed to apply the migration ConfigMap.' }

    foreach ($manifest in @('k8s\02-postgres.yaml', 'k8s\03-redis.yaml', 'k8s\04-kafka.yaml')) {
        & kubectl "--context=$Context" apply -f $manifest
        if ($LASTEXITCODE -ne 0) { throw "Failed to apply $manifest." }
    }

    foreach ($workload in @('statefulset/postgres', 'deployment/redis', 'statefulset/kafka')) {
        & kubectl "--context=$Context" "--namespace=$Namespace" rollout status $workload --timeout=300s
        if ($LASTEXITCODE -ne 0) { throw "$workload did not become ready." }
    }

    & kubectl "--context=$Context" "--namespace=$Namespace" delete job flyway-migrate --ignore-not-found=true
    if ($LASTEXITCODE -ne 0) { throw 'Failed to remove the previous migration Job.' }
    & kubectl "--context=$Context" apply -f 'k8s\05-flyway-job.yaml'
    if ($LASTEXITCODE -ne 0) { throw 'Failed to start the Flyway migration Job.' }
    & kubectl "--context=$Context" "--namespace=$Namespace" wait --for=condition=complete job/flyway-migrate --timeout=300s
    if ($LASTEXITCODE -ne 0) {
        & kubectl "--context=$Context" "--namespace=$Namespace" logs job/flyway-migrate
        throw 'Flyway migrations did not complete.'
    }

    $manifestText = [System.IO.File]::ReadAllText($apiManifest)
    $manifestText = $manifestText.Replace('image: rp-cloud-tool-session-api:local', "image: $Image")
    [System.IO.File]::WriteAllText(
        $renderedApiManifest,
        $manifestText,
        [System.Text.UTF8Encoding]::new($false)
    )
    & kubectl "--context=$Context" apply -f $renderedApiManifest
    if ($LASTEXITCODE -ne 0) { throw 'Failed to apply the API Deployment and Service.' }
    & kubectl "--context=$Context" "--namespace=$Namespace" rollout status deployment/rp-cloud-api --timeout=300s
    if ($LASTEXITCODE -ne 0) { throw 'The API Deployment did not become ready.' }

    & kubectl "--context=$Context" "--namespace=$Namespace" get pods,services
    if ($LASTEXITCODE -ne 0) { throw 'Failed to list deployed Kubernetes resources.' }
}
finally {
    if (Test-Path -LiteralPath $renderedApiManifest) {
        Remove-Item -LiteralPath $renderedApiManifest -Force
    }
    Pop-Location
}
