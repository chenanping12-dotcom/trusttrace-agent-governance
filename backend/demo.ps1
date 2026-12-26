$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080/api/v1'
$headers = @{'X-Demo-Identity'='demo-operator'}
$agents = Invoke-RestMethod "$base/agents" -Headers $headers
$tools = Invoke-RestMethod "$base/tools" -Headers $headers
$agent = $agents.items | Where-Object agentKey -eq 'support-agent' | Select-Object -First 1
$tool = $tools.items | Where-Object toolKey -eq 'service.restart' | Select-Object -First 1
if (-not $agent -or -not $tool) { throw 'Run .\mvnw spring-boot:run -Dspring-boot.run.arguments=--seed-demo first' }
$runId = [guid]::NewGuid()
$session = Invoke-RestMethod "$base/sessions" -Method Post -Headers ($headers + @{'Idempotency-Key'="demo-session-script-$runId"}) -ContentType 'application/json' -Body (@{sessionKey=('script-'+$runId);agentId=$agent.id;subject='demo-operator'} | ConvertTo-Json)
$traceId = [guid]::NewGuid(); $spanId = [guid]::NewGuid()
$span = @{spanId="$spanId";kind='AGENT';name='production restart request';sequenceNo=1;startAt=[DateTime]::UtcNow.ToString('o');status='OK';attributes=@{scenario='production-restart'}}
Invoke-RestMethod "$base/sessions/$($session.id)/traces" -Method Post -Headers ($headers + @{'Idempotency-Key'='demo-trace-script-'+$traceId}) -ContentType 'application/json' -Body (@{traceId="$traceId";rootSpanId="$spanId";spans=@($span)} | ConvertTo-Json -Depth 8) | Out-Null
$decision = Invoke-RestMethod "$base/governance/decisions" -Method Post -Headers ($headers + @{'Idempotency-Key'='demo-decision-script-'+$traceId}) -ContentType 'application/json' -Body (@{traceId="$traceId";spanId="$spanId";agentId="$($agent.id)";toolId="$($tool.id)";input=@{service='billing';environment='prod'};requestedBy='demo-operator';context=@{environment='PRODUCTION'}} | ConvertTo-Json -Depth 8)
$decision | ConvertTo-Json -Depth 8
Write-Output "Timeline: $base/traces/$traceId/timeline"
