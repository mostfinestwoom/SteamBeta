# Read existing test content; temporarily set a vote and restore its original state.
$ErrorActionPreference='Stop'
$base='http://localhost:8080';$web=[Microsoft.PowerShell.Commands.WebRequestSession]::new()
$saved=Get-Content (Join-Path $env:LOCALAPPDATA 'ReplicaSteam/persistence/pilot.credentials.dpapi.json') -Raw|ConvertFrom-Json
$secure=ConvertTo-SecureString $saved.'25010323';$password=[Net.NetworkCredential]::new('',$secure).Password;$secure.Dispose()
$headers=@{};$votePath=$null;$original=0
function Send-Vote([int]$Value){
 if($Value -eq 0){return Invoke-RestMethod $votePath -Method Delete -WebSession $web -Headers $headers}
 return Invoke-RestMethod $votePath -Method Put -WebSession $web -Headers $headers -ContentType 'application/json' -Body (@{value=$Value}|ConvertTo-Json)
}
try {
 $csrf=Invoke-RestMethod "$base/api/auth/csrf" -WebSession $web;$headers[$csrf.headerName]=$csrf.token
 $null=Invoke-RestMethod "$base/api/auth/login" -Method Post -WebSession $web -Headers $headers -Body @{login='25010323';password=$password};$password=$null
 $csrf=Invoke-RestMethod "$base/api/auth/csrf" -WebSession $web;$headers=@{};$headers[$csrf.headerName]=$csrf.token
 $profile=Invoke-RestMethod "$base/api/account" -WebSession $web
 $communities=Invoke-RestMethod "$base/api/me/communities" -WebSession $web
 $community=$communities|Where-Object {$_.slug -eq 'qa-pilot-a'}|Select-Object -First 1
 if(-not $community){throw 'Expected QA membership missing'}
 $root="$base/api/communities/$($community.id)/posts"
 $page=Invoke-RestMethod $root -WebSession $web
 $post=$page.posts|Where-Object {$_.status -eq 'ACTIVE' -and $_.authorAccountId -ne $profile.accountId}|Select-Object -First 1
 if(-not $post){throw 'No suitable existing QA post; no content created'}
 $original=[int]$post.myVote;$votePath="$root/$($post.id)/vote"
 $reply=Send-Vote 1;if($reply.myVote -ne 1){throw 'Vote reconciliation failed'}
 $reply=Send-Vote 0;if($reply.myVote -ne 0){throw 'Vote withdrawal failed'}
 $query=[Uri]::EscapeDataString($post.title)
 $search=Invoke-RestMethod "${root}?query=$query&order=score" -WebSession $web
 if(-not ($search.posts|Where-Object {$_.id -eq $post.id})){throw 'Search did not find visible QA post'}
 Write-Output 'V8 local: login, list, vote, withdrawal and search OK (HTTP API; not JavaFX).'
} finally {
 try {if($votePath){$null=Send-Vote $original;Write-Output 'Original vote restored.'}}
 finally {try {$null=Invoke-RestMethod "$base/api/auth/logout" -Method Post -WebSession $web -Headers $headers}finally{$password=$null;$saved=$null}}
}
