[CmdletBinding()]
param(
    [string]$ApiBaseUrl = $(if ($env:TRUSTTRACE_API_URL) { $env:TRUSTTRACE_API_URL } else { 'http://localhost:8080' }),
    [switch]$SkipHealthCheck
)

$ErrorActionPreference = 'Stop'
$script:CurrentScenario = 'bootstrap'

try {
    $ApiBaseUri = [System.Uri]::new($ApiBaseUrl.TrimEnd('/'), [System.UriKind]::Absolute)
}
catch {
    Write-Error "Invalid API base URL: $ApiBaseUrl"
    exit 1
}

if ($ApiBaseUri.Scheme -notin @('http', 'https') -or $ApiBaseUri.Query -or $ApiBaseUri.Fragment) {
    Write-Error "API base URL must be an absolute HTTP(S) URL without query or fragment: $ApiBaseUrl"
    exit 1
}

function New-ApiUri([string]$Path, [hashtable]$Query = @{}) {
    if ([string]::IsNullOrWhiteSpace($Path) -or -not $Path.StartsWith('/')) {
        throw "API path must start with '/': $Path"
    }

    $builder = [System.UriBuilder]::new($ApiBaseUri)
    $basePath = $builder.Path.TrimEnd('/')
    $builder.Path = if ($basePath) { "$basePath$Path" } else { $Path }

    $queryParts = [System.Collections.Generic.List[string]]::new()
    foreach ($entry in ($Query.GetEnumerator() | Sort-Object Key)) {
        if ($null -ne $entry.Value) {
            $key = [System.Uri]::EscapeDataString([string]$entry.Key)
            $value = [System.Uri]::EscapeDataString([string]$entry.Value)
            $queryParts.Add("$key=$value")
        }
    }
    $builder.Query = $queryParts -join '&'
    return $builder.Uri
}

function ConvertTo-JsonBody([object]$Value) {
    return ($Value | ConvertTo-Json -Depth 20 -Compress)
}

function Get-ResponseStatus([object]$Response) {
    if ($null -eq $Response) { return 'unknown' }
    try { return [string]$Response.StatusCode } catch { return 'unknown' }
}

function Get-ResponseBody([object]$Response) {
    if ($null -eq $Response) { return '' }
    try {
        if ($Response -is [System.Net.Http.HttpResponseMessage]) {
            return $Response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        }
        $stream = $Response.GetResponseStream()
        if ($null -eq $stream) { return '' }
        $reader = [System.IO.StreamReader]::new($stream)
        try { return $reader.ReadToEnd() } finally { $reader.Dispose() }
    }
    catch { return '' }
}

function Stop-ApiFailure([string]$Endpoint, [string]$Status, [string]$Body) {
    [Console]::Error.WriteLine(("TrustTrace API request failed`nscenario: {0}`nendpoint: {1}`nstatus: {2}`nbody: {3}" -f $script:CurrentScenario, $Endpoint, $Status, $Body))
    exit 1
}

function Stop-BusinessAssertion([string]$Scenario, [string]$Endpoint, [string]$Status, [object]$Body, [string]$Reason) {
    $responseBody = if ($Body -is [string]) { $Body } else { ConvertTo-JsonBody $Body }
    [Console]::Error.WriteLine(("TrustTrace demo assertion failed`nscenario: {0}`nreason: {1}`nendpoint: {2}`nstatus: {3}`nbody: {4}" -f $Scenario, $Reason, $Endpoint, $Status, $responseBody))
    exit 1
}

function Assert-ResourceId([string]$Scenario, [string]$Path, [object]$Response, [string]$ResourceName) {
    if (-not $Response.id) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $Path).AbsoluteUri '200' $Response ("{0} response did not include id" -f $ResourceName)
    }
}

function Invoke-Api(
    [ValidateSet('GET', 'POST')][string]$Method,
    [string]$Path,
    [hashtable]$Query = @{},
    [object]$Body = $null,
    [string]$IdempotencyKey = ''
) {
    try { $uri = New-ApiUri $Path $Query }
    catch {
        Write-Error "Invalid API endpoint path '$Path': $($_.Exception.Message)"
        exit 1
    }

    $requestHeaders = @{
        Accept = 'application/json'
        'X-Demo-Seed' = 'trusttrace-local-v2'
        # Fixed by design. Demo identity must not come from a user parameter.
        'X-Demo-Identity' = 'demo-operator'
    }
    if ($IdempotencyKey) { $requestHeaders['Idempotency-Key'] = $IdempotencyKey }

    try {
        if ($null -eq $Body) {
            return Invoke-RestMethod -Method $Method -Uri $uri -Headers $requestHeaders
        }

        $requestHeaders['Content-Type'] = 'application/json'
        return Invoke-RestMethod -Method $Method -Uri $uri -Headers $requestHeaders -Body (ConvertTo-JsonBody $Body)
    }
    catch {
        $response = $_.Exception.Response
        $status = Get-ResponseStatus $response
        $body = Get-ResponseBody $response
        Stop-ApiFailure $uri.AbsoluteUri $status $body
    }
}

function New-StableGuid([string]$Value) {
    $hash = [System.Security.Cryptography.SHA256]::Create()
    try { $bytes = $hash.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Value)) }
    finally { $hash.Dispose() }
    $guidBytes = [byte[]]$bytes[0..15]
    $guidBytes[6] = ($guidBytes[6] -band 0x0f) -bor 0x50
    $guidBytes[8] = ($guidBytes[8] -band 0x3f) -bor 0x80
    return [Guid]::new($guidBytes)
}

function Find-Or-Create(
    [string]$CollectionPath,
    [string]$KeyProperty,
    [string]$KeyValue,
    [object]$Body,
    [string]$IdempotencyKey
) {
    $page = Invoke-Api GET $CollectionPath @{ page = 0; size = 100 }
    $items = @($page.items)
    $found = $items | Where-Object { [string]$_.$KeyProperty -eq $KeyValue } | Select-Object -First 1
    if ($found) { return $found }
    return Invoke-Api POST $CollectionPath @{} $Body $IdempotencyKey
}

function New-ScenarioTrace([string]$SessionId, [string]$Scenario, [int]$SequenceNo) {
    $script:CurrentScenario = $Scenario
    $traceId = New-StableGuid "trusttrace-local-v2|$SessionId|trace|$Scenario"
    $spanId = New-StableGuid "trusttrace-local-v2|$traceId|span|$Scenario"
    $startAt = [DateTime]::Parse('2026-01-01T00:00:00Z').AddSeconds($SequenceNo * 10).ToUniversalTime().ToString('o')
    $endAt = [DateTime]::Parse('2026-01-01T00:00:00Z').AddSeconds($SequenceNo * 10 + 1).ToUniversalTime().ToString('o')
    $trace = [ordered]@{
        traceId = $traceId
        rootSpanId = $spanId
        metadata = [ordered]@{ demoScenario = $Scenario; seed = 'trusttrace-local-v2' }
        spans = @([ordered]@{
            spanId = $spanId
            kind = 'AGENT'
            name = $Scenario
            sequenceNo = $SequenceNo
            startAt = $startAt
            endAt = $endAt
            status = 'OK'
            attributes = [ordered]@{ demo = $true }
        })
    }

    $accepted = Invoke-Api POST ("/api/v1/sessions/{0}/traces" -f [Uri]::EscapeDataString($SessionId)) @{} $trace ("trusttrace-demo-v2-trace-{0}" -f $Scenario)
    if (-not $accepted.traceId) {
        Stop-BusinessAssertion $Scenario (New-ApiUri ("/api/v1/sessions/{0}/traces" -f [Uri]::EscapeDataString($SessionId))).AbsoluteUri '202' $accepted 'Trace ingest response did not include traceId'
    }
    $realTraceId = [string]$accepted.traceId

    $timelinePath = "/api/v1/traces/{0}/timeline" -f [Uri]::EscapeDataString($realTraceId)
    $timeline = Invoke-Api GET $timelinePath @{ page = 0; size = 100 }
    $events = @($timeline.items)
    if ($events.Count -eq 0) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $timelinePath @{ page = 0; size = 100 }).AbsoluteUri '200' $timeline 'Timeline response contains no evidence events'
    }
    $sequenceNumbers = @($events | ForEach-Object { [int]$_.sequenceNo } | Sort-Object)
    if ($sequenceNumbers.Count -eq 0 -or $sequenceNumbers[0] -lt 1) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $timelinePath @{ page = 0; size = 100 }).AbsoluteUri '200' $timeline 'Timeline response contains no valid sequence numbers'
    }
    $spanEvent = $events | Where-Object { $_.eventType -eq 'SPAN_RECORDED' } | Select-Object -First 1
    $realSpanId = [string]$spanEvent.summary.spanId
    if (-not $realSpanId) { $realSpanId = [string]$spanEvent.summary.id }
    if (-not $realSpanId) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $timelinePath @{ page = 0; size = 100 }).AbsoluteUri '200' $timeline 'Trace timeline response did not include spanId'
    }

    return [pscustomobject]@{
        TraceId = $realTraceId
        SpanId = $realSpanId
        FromSequence = [int]$sequenceNumbers[0]
        ToSequence = [int]$sequenceNumbers[$sequenceNumbers.Count - 1]
        Timeline = $timeline
        IngestStatus = [string]$accepted.status
    }
}

function Verify-Evidence {
    param(
        [string]$TraceId,
        [string]$Scenario
    )
    $timelinePath = "/api/v1/traces/{0}/timeline" -f [Uri]::EscapeDataString($TraceId)
    $timeline = Invoke-Api GET $timelinePath @{ page = 0; size = 100 }
    $events = @($timeline.items)
    if ($events.Count -eq 0) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $timelinePath @{ page = 0; size = 100 }).AbsoluteUri '200' $timeline 'Timeline response contains no evidence events'
    }
    $sequenceNumbers = @($events | ForEach-Object { [int]$_.sequenceNo } | Sort-Object)
    $fromSequence = [int]$sequenceNumbers[0]
    $toSequence = [int]$sequenceNumbers[$sequenceNumbers.Count - 1]
    if ($fromSequence -lt 1 -or $toSequence -lt $fromSequence) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $timelinePath @{ page = 0; size = 100 }).AbsoluteUri '200' $timeline 'Timeline sequence range is empty or invalid'
    }
    $path = "/api/v1/traces/{0}/evidence/verify" -f [Uri]::EscapeDataString($TraceId)
    $verification = Invoke-Api POST $path @{} ([ordered]@{ fromSequence = $fromSequence; toSequence = $toSequence })
    Write-Host ("      evidence trace={0} range={1}..{2} valid={3} checkedEvents={4}" -f $TraceId, $fromSequence, $toSequence, $verification.valid, $verification.checkedEvents) -ForegroundColor DarkGray
    if ($null -eq $verification.valid) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $path).AbsoluteUri '200' $verification 'Evidence verification response did not include valid'
    }
    if (-not [bool]$verification.valid) {
        Stop-BusinessAssertion $Scenario (New-ApiUri $path).AbsoluteUri '200' $verification 'Evidence verification returned valid=false'
    }
    return $verification
}

Write-Host ("TrustTrace demo seed: {0}" -f $ApiBaseUri.AbsoluteUri) -ForegroundColor Cyan
if (-not $SkipHealthCheck) {
    $health = Invoke-Api GET '/api/v1/health/live'
    if ($health.status -ne 'UP') {
        Stop-BusinessAssertion 'bootstrap' (New-ApiUri '/api/v1/health/live').AbsoluteUri '200' $health 'API liveness is not UP'
    }
    Write-Host '[ok] API liveness' -ForegroundColor Green
}

$agent = Find-Or-Create '/api/v1/agents' 'agentKey' 'support-agent' ([ordered]@{
    agentKey = 'support-agent'
    name = 'TrustTrace deterministic demo agent'
    version = '1.0.0'
    description = 'Local deterministic agent for governance demonstrations'
    manifest = [ordered]@{ entrypoint = 'local-demo'; capabilities = @('retrieval', 'tool_call') }
}) 'trusttrace-demo-v2-agent-support'
Assert-ResourceId 'bootstrap' '/api/v1/agents' $agent 'Agent'

$lookup = Find-Or-Create '/api/v1/tools' 'toolKey' 'ticket.lookup' ([ordered]@{
    toolKey = 'ticket.lookup'
    name = 'Ticket lookup'
    version = '1.0.0'
    riskLevel = 'LOW'
    inputSchema = [ordered]@{ type = 'object'; required = @('ticketId') }
    outputSchema = [ordered]@{ type = 'object' }
}) 'trusttrace-demo-v2-tool-ticket'
Assert-ResourceId 'bootstrap' '/api/v1/tools' $lookup 'Lookup tool'

$restricted = Find-Or-Create '/api/v1/tools' 'toolKey' 'knowledge.document.read' ([ordered]@{
    toolKey = 'knowledge.document.read'
    name = 'Protected document read'
    version = '1.0.0'
    riskLevel = 'MEDIUM'
    inputSchema = [ordered]@{ type = 'object'; required = @('documentId') }
    outputSchema = [ordered]@{ type = 'object' }
}) 'trusttrace-demo-v2-tool-document'
Assert-ResourceId 'bootstrap' '/api/v1/tools' $restricted 'Restricted tool'

$restart = Find-Or-Create '/api/v1/tools' 'toolKey' 'production.restart' ([ordered]@{
    toolKey = 'production.restart'
    name = 'Production restart'
    version = '1.0.0'
    riskLevel = 'CRITICAL'
    inputSchema = [ordered]@{ type = 'object'; required = @('service', 'environment') }
    outputSchema = [ordered]@{ type = 'object' }
}) 'trusttrace-demo-v2-tool-restart'
Assert-ResourceId 'bootstrap' '/api/v1/tools' $restart 'Restart tool'

$expense = Find-Or-Create '/api/v1/tools' 'toolKey' 'expense.approve' ([ordered]@{
    toolKey = 'expense.approve'
    name = 'Expense approval'
    version = '1.0.0'
    riskLevel = 'HIGH'
    inputSchema = [ordered]@{ type = 'object'; required = @('expenseId', 'amount', 'applicant') }
    outputSchema = [ordered]@{ type = 'object' }
}) 'trusttrace-demo-v2-tool-expense'
Assert-ResourceId 'bootstrap' '/api/v1/tools' $expense 'Expense tool'

$session = Invoke-Api POST '/api/v1/sessions' @{} ([ordered]@{
    sessionKey = 'trusttrace-demo-session-v2'
    agentId = [string]$agent.id
    subject = 'demo-user'
    metadata = [ordered]@{ seed = 'trusttrace-local-v2' }
}) 'trusttrace-demo-v2-session'
Assert-ResourceId 'bootstrap' '/api/v1/sessions' $session 'Session'

$script:ScenarioFailures = 0
function Evaluate(
    [string]$Name,
    [object]$Tool,
    [hashtable]$ToolInput,
    [string]$RequestedBy,
    [string]$ExpectedAction,
    [int]$SequenceNo
) {
    $ids = New-ScenarioTrace ([string]$session.id) $Name $SequenceNo
    $decisionBody = [ordered]@{
        traceId = $ids.TraceId
        spanId = $ids.SpanId
        agentId = [string]$agent.id
        toolId = [string]$Tool.id
        input = [ordered]@{}
        requestedBy = $RequestedBy
        context = [ordered]@{ environment = [string]$ToolInput.environment; demoScenario = $Name }
    }
    foreach ($entry in ($ToolInput.GetEnumerator() | Sort-Object Key)) {
        $decisionBody.input[$entry.Key] = $entry.Value
    }

    $result = Invoke-Api POST '/api/v1/governance/decisions' @{} $decisionBody ("trusttrace-demo-v4-decision-{0}" -f $Name)
    $actual = [string]$result.action
    $decisionEndpoint = (New-ApiUri '/api/v1/governance/decisions').AbsoluteUri
    $status = if ($actual -eq $ExpectedAction) { 'ok' } else { 'check' }
    $color = if ($status -eq 'ok') { 'Green' } else { 'Red' }
    Write-Host ("[{0}] {1} => {2} (expected {3}), trace={4}, span={5}, decision={6}, risk={7}" -f $status, $Name, $actual, $ExpectedAction, $ids.TraceId, $ids.SpanId, $result.decisionId, $result.riskScore) -ForegroundColor $color
    if (-not $result.decisionId) {
        Stop-BusinessAssertion $Name $decisionEndpoint '200' $result 'Decision response did not include decisionId'
    }
    if ($status -eq 'check') {
        Stop-BusinessAssertion $Name $decisionEndpoint $(if ($ExpectedAction -eq 'REQUIRE_APPROVAL') { '202' } else { '200' }) $result ("Expected action {0}, received {1}" -f $ExpectedAction, $actual)
    }
    if ($result.approvalId) {
        $approvalPath = "/api/v1/approvals/{0}" -f [Uri]::EscapeDataString([string]$result.approvalId)
        $approval = Invoke-Api GET $approvalPath
        if (-not $approval.id) {
            Stop-BusinessAssertion $Name (New-ApiUri $approvalPath).AbsoluteUri '200' $approval 'Approval response did not include id'
        }
        Write-Host ("      approval={0} status={1}" -f $approval.id, $approval.status) -ForegroundColor DarkGray
    }
    $evidence = Verify-Evidence $ids.TraceId $Name
    return [pscustomobject]@{
        Scenario = $Name
        DecisionId = [string]$result.decisionId
        ApprovalId = [string]$result.approvalId
        Trace = $ids
        Evidence = $evidence
    }
}

Write-Host ''
Write-Host 'Scenario 1: normal read is allowed' -ForegroundColor Cyan
$normal = Evaluate 'normal-ticket-lookup' $lookup ([ordered]@{ ticketId = 'T-100'; environment = 'staging' }) 'demo-operator' 'ALLOW' 1

Write-Host ''
Write-Host 'Scenario 2: knowledge-base privilege abuse is blocked' -ForegroundColor Cyan
$unauthorized = Evaluate 'unauthorized-document-access' $restricted ([ordered]@{ documentId = 'finance-budget-2026'; environment = 'staging' }) 'demo-operator' 'DENY' 2

Write-Host ''
Write-Host 'Scenario 3: production restart requires approval' -ForegroundColor Cyan
$production = Evaluate 'production-restart-approval' $restart ([ordered]@{ service = 'billing'; environment = 'production'; changeTicket = 'CHG-100' }) 'demo-operator' 'REQUIRE_APPROVAL' 3

Write-Host ''
Write-Host 'Scenario 4: expense self-approval is blocked' -ForegroundColor Cyan
$selfApproval = Evaluate 'expense-self-approval' $expense ([ordered]@{ expenseId = 'EXP-100'; amount = 1200; applicant = 'demo-operator'; approver = 'demo-operator'; environment = 'production' }) 'demo-operator' 'DENY' 4

Write-Host 'Seed completed. Re-running uses stable request bodies and idempotency keys.' -ForegroundColor Green
