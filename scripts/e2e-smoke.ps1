$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$script:ApiBase = 'http://localhost:18080/api/v1'
$script:FrontendBase = 'http://localhost:15173'
$script:Origin = 'http://localhost:15173'
$script:Passed = 0

function Assert-True($condition, [string]$message) {
    if (-not $condition) { throw "ASSERTION FAILED: $message" }
    $script:Passed++
    Write-Host "PASS: $message"
}

function New-Session([string]$name) {
    $handler = New-Object System.Net.Http.HttpClientHandler
    $handler.CookieContainer = New-Object System.Net.CookieContainer
    $handler.UseCookies = $true
    $client = New-Object System.Net.Http.HttpClient($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(90)
    return [pscustomobject]@{ Name = $name; Client = $client; Jar = $handler.CookieContainer }
}

function Get-JarCookie($session, [string]$name) {
    $cookies = $session.Jar.GetCookies([Uri]'http://localhost:18080/api/v1/auth/login')
    foreach ($c in $cookies) { if ($c.Name -eq $name) { return $c } }
    return $null
}

function Invoke-Api {
    param(
        $Session,
        [string]$Method,
        [string]$Path,
        $Body = $null,
        [hashtable]$ExtraHeaders = @{},
        [string]$Platform = 'web',
        [switch]$NoCsrf,
        [string]$FullUrl = ''
    )
    $uri = if ($FullUrl) { $FullUrl } else { $script:ApiBase + $Path }
    $req = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method.ToUpper()), $uri)
    [void]$req.Headers.TryAddWithoutValidation('Origin', $script:Origin)
    if ($Platform) { [void]$req.Headers.TryAddWithoutValidation('X-Client-Platform', $Platform) }
    foreach ($key in $ExtraHeaders.Keys) { [void]$req.Headers.TryAddWithoutValidation($key, $ExtraHeaders[$key]) }
    $unsafe = @('POST', 'PUT', 'PATCH', 'DELETE') -contains $Method.ToUpper()
    if ($unsafe -and -not $NoCsrf -and $Platform -eq 'web') {
        $csrf = Get-JarCookie $Session 'lb_csrf'
        if ($csrf) { [void]$req.Headers.TryAddWithoutValidation('X-CSRF-Token', $csrf.Value) }
    }
    if ($null -ne $Body) {
        $json = if ($Body -is [string]) { $Body } else { $Body | ConvertTo-Json -Depth 12 -Compress }
        $req.Content = New-Object System.Net.Http.StringContent($json, [System.Text.Encoding]::UTF8, 'application/json')
    }
    $resp = $Session.Client.SendAsync($req).GetAwaiter().GetResult()
    $bytes = $resp.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
    $text = [System.Text.Encoding]::UTF8.GetString($bytes)
    $headers = @{}
    foreach ($h in $resp.Headers) { $headers[$h.Key.ToLower()] = ($h.Value -join ',') }
    foreach ($h in $resp.Content.Headers) { $headers[$h.Key.ToLower()] = ($h.Value -join ',') }
    $result = [pscustomobject]@{
        Status  = [int]$resp.StatusCode
        Text    = $text
        Bytes   = $bytes
        Headers = $headers
    }
    $resp.Dispose()
    return $result
}

function Invoke-Multipart {
    param($Session, [string]$Path, [hashtable]$Fields, [string]$FileName, [byte[]]$FileBytes)
    $req = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Post, ($script:ApiBase + $Path))
    [void]$req.Headers.TryAddWithoutValidation('Origin', $script:Origin)
    [void]$req.Headers.TryAddWithoutValidation('X-Client-Platform', 'web')
    $csrf = Get-JarCookie $Session 'lb_csrf'
    if ($csrf) { [void]$req.Headers.TryAddWithoutValidation('X-CSRF-Token', $csrf.Value) }
    $form = New-Object System.Net.Http.MultipartFormDataContent
    foreach ($key in $Fields.Keys) {
        $fieldContent = New-Object System.Net.Http.StringContent([string]$Fields[$key], [System.Text.Encoding]::UTF8)
        [void]$form.Add($fieldContent, $key)
    }
    $fileContent = New-Object System.Net.Http.ByteArrayContent(, $FileBytes)
    $fileContent.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::Parse('application/pdf')
    [void]$form.Add($fileContent, 'documents', $FileName)
    $req.Content = $form
    $resp = $Session.Client.SendAsync($req).GetAwaiter().GetResult()
    $bytes = $resp.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
    $text = [System.Text.Encoding]::UTF8.GetString($bytes)
    $result = [pscustomobject]@{ Status = [int]$resp.StatusCode; Text = $text; Bytes = $bytes }
    $resp.Dispose()
    return $result
}

$today = [DateTime]::UtcNow.Date
$stamp = [DateTime]::UtcNow.ToString('HHmmss') + '-' + (Get-Random -Minimum 100 -Maximum 999)
$providerEmail = "smoke-provider-$stamp@lendbridge.local"
$recipientEmail = "smoke-recipient-$stamp@lendbridge.local"
$memberPassword = 'Member@2026!'

try {
    # ---------------------------------------------------------------- frontend
    $plain = New-Object System.Net.Http.HttpClient
    $front = $plain.GetAsync($script:FrontendBase + '/').GetAwaiter().GetResult()
    $frontHtml = $front.Content.ReadAsStringAsync().GetAwaiter().GetResult()
    Assert-True ([int]$front.StatusCode -eq 200) "Frontend dev server responds 200 at $($script:FrontendBase)"
    Assert-True ($frontHtml -match '<div id="root">' -and $frontHtml -match 'LendBridge') "Frontend index.html serves the LendBridge React shell"
    $spaRoute = $plain.GetAsync($script:FrontendBase + '/login').GetAwaiter().GetResult()
    Assert-True ([int]$spaRoute.StatusCode -eq 200) "Frontend SPA fallback serves /login"
    $mainJs = $plain.GetAsync($script:FrontendBase + '/src/main.tsx').GetAwaiter().GetResult()
    $mainJsText = $mainJs.Content.ReadAsStringAsync().GetAwaiter().GetResult()
    Assert-True ([int]$mainJs.StatusCode -eq 200 -and $mainJsText -match 'createRoot') "Vite transforms and serves the app entry module"
    $plain.Dispose()

    # ---------------------------------------------------------------- CORS + public settings
    $anon = New-Session 'anon'
    $public = Invoke-Api $anon 'GET' '/settings/public'
    Assert-True ($public.Status -eq 200) "GET /settings/public is anonymous (200)"
    Assert-True ($public.Headers['access-control-allow-origin'] -eq $script:Origin) "CORS allows the frontend origin"
    Assert-True ($public.Headers['access-control-allow-credentials'] -eq 'true') "CORS allows credentials"
    $pub = $public.Text | ConvertFrom-Json
    Assert-True ($pub.organizationName -eq 'LendBridge Financial Services' -and $pub.currencyCode -eq 'INR') "Public settings expose the seeded organization and currency"
    Assert-True ($pub.PSObject.Properties.Name -contains 'statementFooter' -and $pub.PSObject.Properties.Name -contains 'supportEmail') "Public settings expose footer and support email"

    # preflight
    $preReq = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::Options, ($script:ApiBase + '/auth/login'))
    [void]$preReq.Headers.TryAddWithoutValidation('Origin', $script:Origin)
    [void]$preReq.Headers.TryAddWithoutValidation('Access-Control-Request-Method', 'POST')
    [void]$preReq.Headers.TryAddWithoutValidation('Access-Control-Request-Headers', 'content-type,x-csrf-token,x-client-platform')
    $preResp = $anon.Client.SendAsync($preReq).GetAwaiter().GetResult()
    $preHeaders = @{}
    foreach ($h in $preResp.Headers) { $preHeaders[$h.Key.ToLower()] = ($h.Value -join ',') }
    Assert-True ([int]$preResp.StatusCode -eq 200 -and $preHeaders['access-control-allow-origin'] -eq $script:Origin) "CORS preflight for /auth/login succeeds"
    Assert-True ($preHeaders['access-control-allow-headers'] -match 'x-csrf-token') "CORS preflight permits the X-CSRF-Token header"
    $preResp.Dispose()

    # ---------------------------------------------------------------- admin web login + CSRF
    $admin = New-Session 'admin'
    $login = Invoke-Api $admin 'POST' '/auth/login' @{ email = 'admin@lendbridge.local'; password = 'ChangeMe@2026!' }
    Assert-True ($login.Status -eq 200) "Bootstrap admin can sign in through the live API (got $($login.Status): $($login.Text))"
    $loginBody = $login.Text | ConvertFrom-Json
    Assert-True ($loginBody.user.role -eq 'ADMIN' -and $loginBody.user.email -eq 'admin@lendbridge.local') "Login returns the admin profile"
    $accessCookie = Get-JarCookie $admin 'lb_access'
    $refreshCookie = Get-JarCookie $admin 'lb_refresh'
    $csrfCookie = Get-JarCookie $admin 'lb_csrf'
    Assert-True ($null -ne $accessCookie -and $accessCookie.HttpOnly) "lb_access cookie is HttpOnly"
    Assert-True ($null -ne $refreshCookie -and $refreshCookie.HttpOnly -and $refreshCookie.Path -eq '/api/v1/auth') "lb_refresh cookie is HttpOnly and scoped to /api/v1/auth"
    Assert-True ($null -ne $csrfCookie -and -not $csrfCookie.HttpOnly) "lb_csrf cookie is readable by the SPA (double-submit)"

    $me = Invoke-Api $admin 'GET' '/users/me'
    Assert-True ($me.Status -eq 200 -and ($me.Text | ConvertFrom-Json).role -eq 'ADMIN') "Cookie-authenticated GET /users/me succeeds"

    $noCsrf = Invoke-Api $admin 'POST' '/admin/invitations' @{ name = 'No Csrf'; email = "nocsrf-$stamp@lendbridge.local"; role = 'FUNDS_PROVIDER' } -NoCsrf
    Assert-True ($noCsrf.Status -eq 403 -and ($noCsrf.Text | ConvertFrom-Json).errorCode -eq 'CSRF_TOKEN_INVALID') "Unsafe cookie-authenticated request without X-CSRF-Token is rejected (403 CSRF_TOKEN_INVALID)"

    # ---------------------------------------------------------------- invitation -> provider account
    $invite = Invoke-Api $admin 'POST' '/admin/invitations' @{ name = 'Smoke Provider'; email = $providerEmail; role = 'FUNDS_PROVIDER' }
    Assert-True ($invite.Status -eq 201) "Admin creates a Funds Provider invitation (got $($invite.Status): $($invite.Text))"
    $inv = $invite.Text | ConvertFrom-Json
    Assert-True ($inv.inviteUrl -and $inv.inviteUrl.StartsWith($script:FrontendBase + '/accept-invitation?token=')) "Invitation link is returned while MAIL_ENABLED=false and targets the frontend"
    $providerToken = $inv.inviteUrl.Substring($inv.inviteUrl.IndexOf('token=') + 6)

    $preview = Invoke-Api $anon 'GET' "/auth/invitation?token=$providerToken"
    Assert-True ($preview.Status -eq 200) "Anonymous invitation preview succeeds"
    $prev = $preview.Text | ConvertFrom-Json
    Assert-True ($prev.email -match '\*\*\*' -and $prev.role -eq 'FUNDS_PROVIDER' -and $prev.status -eq 'PENDING') "Invitation preview returns masked email, role and status"

    $accept = Invoke-Api $anon 'POST' '/auth/accept-invitation' @{ token = $providerToken; password = $memberPassword }
    Assert-True ($accept.Status -eq 201) "Invited provider accepts the invitation (got $($accept.Status): $($accept.Text))"
    $providerUser = $accept.Text | ConvertFrom-Json
    $providerId = [long]$providerUser.id

    $provider = New-Session 'provider'
    $pLogin = Invoke-Api $provider 'POST' '/auth/login' @{ email = $providerEmail; password = $memberPassword }
    Assert-True ($pLogin.Status -eq 200 -and ($pLogin.Text | ConvertFrom-Json).user.role -eq 'FUNDS_PROVIDER') "New provider signs in"
    $pAccount = Invoke-Api $provider 'GET' '/provider/account'
    Assert-True ($pAccount.Status -eq 200 -and ($pAccount.Text | ConvertFrom-Json).ledger -eq 'PROVIDER') "Provider account context reports the PROVIDER ledger"
    Assert-True ((Invoke-Api $provider 'GET' '/admin/dashboard').Status -eq 403) "Provider cannot access admin endpoints (403)"

    # ---------------------------------------------------------------- KYC submit + approve + notifications
    $pdfBytes = [System.Text.Encoding]::ASCII.GetBytes("%PDF-1.4`n1 0 obj`n<<>>`nendobj`ntrailer`n<<>>`n%%EOF`n")
    $kyc = Invoke-Multipart $provider '/kyc/me' @{
        fullName = 'Smoke Provider Legal Name'; dateOfBirth = '1990-05-14'; phone = '+91 98765 43210'
        address = '12 Smoke Street, Pune 411001'; idDocumentType = 'PASSPORT'; idDocumentNumber = 'P9988776'
    } 'smoke-passport.pdf' $pdfBytes
    Assert-True ($kyc.Status -eq 200) "Provider submits KYC with a private PDF document (got $($kyc.Status): $($kyc.Text))"
    $kycBody = $kyc.Text | ConvertFrom-Json
    Assert-True ($kycBody.status -eq 'PENDING') "KYC submission is PENDING review"
    $kycId = [long]$kycBody.id

    $approve = Invoke-Api $admin 'PATCH' "/admin/kyc/$kycId/approve"
    Assert-True ($approve.Status -eq 200 -and ($approve.Text | ConvertFrom-Json).status -eq 'APPROVED') "Admin approves KYC"
    $unread = (Invoke-Api $provider 'GET' '/notifications/unread-count').Text | ConvertFrom-Json
    Assert-True ([int]$unread.count -ge 2) "Provider received welcome + KYC-approved notifications (unread=$($unread.count))"
    $notifList = (Invoke-Api $provider 'GET' '/notifications?size=20').Text | ConvertFrom-Json
    Assert-True ($notifList.content[0].type -eq 'KYC_APPROVED' -and $notifList.content[0].read -eq $false) "Notifications are newest-first with read state"
    $readOne = Invoke-Api $provider 'PATCH' ("/notifications/" + $notifList.content[0].id + '/read')
    Assert-True ($readOne.Status -eq 200 -and ($readOne.Text | ConvertFrom-Json).read -eq $true) "Single notification can be marked read"
    $readAll = Invoke-Api $provider 'POST' '/notifications/read-all'
    Assert-True ($readAll.Status -eq 200 -and [int](($readAll.Text | ConvertFrom-Json).updated) -ge 1) "Mark-all-read updates remaining unread notifications"
    $unreadAfter = (Invoke-Api $provider 'GET' '/notifications/unread-count').Text | ConvertFrom-Json
    Assert-True ([int]$unreadAfter.count -eq 0) "Unread count is zero after mark-all-read"

    # ---------------------------------------------------------------- recipient account
    $invR = Invoke-Api $admin 'POST' '/admin/invitations' @{ name = 'Smoke Recipient'; email = $recipientEmail; role = 'FUNDS_RECIPIENT' }
    Assert-True ($invR.Status -eq 201) "Admin creates a Funds Recipient invitation"
    $invRToken = ($invR.Text | ConvertFrom-Json).inviteUrl
    $invRToken = $invRToken.Substring($invRToken.IndexOf('token=') + 6)
    $anon2 = New-Session 'anon2'
    $acceptR = Invoke-Api $anon2 'POST' '/auth/accept-invitation' @{ token = $invRToken; password = $memberPassword }
    Assert-True ($acceptR.Status -eq 201) "Invited recipient accepts the invitation"
    $recipientId = [long](($acceptR.Text | ConvertFrom-Json).id)
    $recipient = New-Session 'recipient'
    $rLogin = Invoke-Api $recipient 'POST' '/auth/login' @{ email = $recipientEmail; password = $memberPassword }
    Assert-True ($rLogin.Status -eq 200 -and ($rLogin.Text | ConvertFrom-Json).user.role -eq 'FUNDS_RECIPIENT') "New recipient signs in"
    Assert-True ((Invoke-Api $recipient 'GET' '/provider/account').Status -eq 403) "Recipient cannot access provider portal endpoints (403)"

    # ---------------------------------------------------------------- provider ledger: funds received + payment
    $effectiveFrom = $today.AddDays(-30).ToString('yyyy-MM-dd')
    $firstDue = $today.AddDays(5).ToString('yyyy-MM-dd')
    $frCreate = Invoke-Api $admin 'POST' '/admin/funds-received' @{
        providerUserId = $providerId; amountProvided = 30000.00; dateReceived = $effectiveFrom; annualRate = 0
        tenureMonths = 3; firstDueDate = $firstDue; calculationMethod = 'REDUCING_BALANCE'; remarks = 'Live smoke test record'
    }
    Assert-True ($frCreate.Status -eq 201) "Admin creates a Funds Received draft (got $($frCreate.Status): $($frCreate.Text))"
    $fr = $frCreate.Text | ConvertFrom-Json
    Assert-True ($fr.status -eq 'DRAFT' -and $fr.reference -match '^FR-\d{6}$' -and $fr.schedule.Count -eq 0) "Draft funds-received record returns a reference and no schedule until posted"
    $frId = [long]$fr.id
    $frPost = Invoke-Api $admin 'POST' ("/admin/funds-received/$frId/post")
    $frPosted = $frPost.Text | ConvertFrom-Json
    Assert-True ($frPost.Status -eq 200 -and $frPosted.status -eq 'ACTIVE' -and $frPosted.schedule.Count -eq 3) "Draft funds-received record is posted to ACTIVE with a 3-installment schedule"
    Assert-True ((Invoke-Api $admin 'POST' ("/admin/funds-received/$frId/post")).Status -eq 422) "Re-posting an active record is rejected (422)"

    $pp = Invoke-Api $admin 'POST' '/admin/provider-payments' @{
        fundsReceivedId = $frId; paymentDate = $today.ToString('yyyy-MM-dd'); amount = 4000.00
        reference = "UTR-SMOKE-$stamp"; method = 'BANK_TRANSFER'; remarks = 'Live smoke provider payment'
    }
    Assert-True ($pp.Status -eq 201) "Admin records a provider payment (got $($pp.Status): $($pp.Text))"
    $ppBody = $pp.Text | ConvertFrom-Json
    $ppId = [long]$ppBody.id
    Assert-True ($ppBody.systemReference -match '^PP-\d{6}$' -and $ppBody.allocations.Count -eq 1 -and [int]$ppBody.allocations[0].installmentNumber -eq 1) "Provider payment is allocated oldest-first to installment #1"
    $over = Invoke-Api $admin 'POST' '/admin/provider-payments' @{
        fundsReceivedId = $frId; paymentDate = $today.ToString('yyyy-MM-dd'); amount = 26000.01; method = 'UPI'
    }
    Assert-True ($over.Status -eq 422 -and ($over.Text | ConvertFrom-Json).errorCode -eq 'PAYMENT_EXCEEDS_OUTSTANDING') "Overpayment is rejected (422 PAYMENT_EXCEEDS_OUTSTANDING)"

    $pDash = (Invoke-Api $provider 'GET' '/provider/dashboard').Text | ConvertFrom-Json
    Assert-True (([decimal]$pDash.totalPaid -eq 4000.00) -and ([decimal]$pDash.totalOutstanding -eq 26000.00)) "Provider dashboard shows totalPaid 4000.00 and totalOutstanding 26000.00"
    $pPayments = (Invoke-Api $provider 'GET' ("/provider/payments?fundsReceivedId=$frId")).Text | ConvertFrom-Json
    Assert-True ([int]$pPayments.totalElements -eq 1 -and $pPayments.content[0].systemReference -eq $ppBody.systemReference) "Provider portal payments filter by record"
    $pFunds = (Invoke-Api $provider 'GET' ("/provider/funds/$frId")).Text | ConvertFrom-Json
    Assert-True ($pFunds.status -eq 'ACTIVE' -and $pFunds.schedule[0].paymentStatus -eq 'PARTIALLY_PAID') "Provider portal record detail shows partially paid first installment"

    # ---------------------------------------------------------------- recipient ledger: funds disbursed + payment + reversal
    $disbDate = $today.AddDays(-5).ToString('yyyy-MM-dd')
    $firstDueR = $today.AddDays(3).ToString('yyyy-MM-dd')
    $fdCreate = Invoke-Api $admin 'POST' '/admin/funds-disbursed' @{
        recipientUserId = $recipientId; amountDisbursed = 20000.00; disbursementDate = $disbDate; annualRate = 12
        tenureMonths = 2; firstDueDate = $firstDueR; calculationMethod = 'REDUCING_BALANCE'; remarks = 'Live smoke disbursement'
    }
    Assert-True ($fdCreate.Status -eq 201) "Admin creates a Funds Disbursed draft (got $($fdCreate.Status): $($fdCreate.Text))"
    $fd = $fdCreate.Text | ConvertFrom-Json
    Assert-True ($fd.reference -match '^FD-\d{6}$' -and $fd.schedule.Count -eq 0) "Funds disbursed draft carries an FD- reference and no schedule until posted"
    $fdId = [long]$fd.id
    $fdPost = Invoke-Api $admin 'POST' ("/admin/funds-disbursed/$fdId/post")
    $fdActive = $fdPost.Text | ConvertFrom-Json
    Assert-True ($fdPost.Status -eq 200 -and $fdActive.status -eq 'ACTIVE' -and $fdActive.schedule.Count -eq 2) "Draft funds-disbursed record is posted to ACTIVE with a 2-installment EMI schedule"
    $scheduledSum = 0.0; foreach ($line in $fdActive.schedule) { $scheduledSum += [double]$line.scheduledAmount }
    Assert-True ([Math]::Abs($scheduledSum - [double]$fdActive.totalScheduledAmount) -lt 0.005) "EMI schedule rows sum exactly to totalScheduledAmount"

    $rp = Invoke-Api $admin 'POST' '/admin/recipient-payments' @{
        fundsDisbursedId = $fdId; paymentDate = $today.ToString('yyyy-MM-dd'); amount = 5000.00
        reference = "UPI-SMOKE-$stamp"; method = 'UPI'; remarks = 'Live smoke recipient payment'
    }
    Assert-True ($rp.Status -eq 201) "Admin records a recipient payment"
    $rpBody = $rp.Text | ConvertFrom-Json
    $rpId = [long]$rpBody.id
    Assert-True ($rpBody.systemReference -match '^RP-\d{6}$' -and $rpBody.status -eq 'POSTED') "Recipient payment is posted with RP- reference"

    $reverse = Invoke-Api $admin 'POST' ("/admin/payments/$rpId/reverse") @{ paymentType = 'RECIPIENT'; reason = 'Live smoke reversal' }
    Assert-True ($reverse.Status -eq 200 -and ($reverse.Text | ConvertFrom-Json).status -eq 'REVERSED') "Unified reversal endpoint reverses the recipient payment"
    $fdAfter = (Invoke-Api $admin 'GET' ("/admin/funds-disbursed/$fdId")).Text | ConvertFrom-Json
    Assert-True (([decimal]$fdAfter.totalPaidAmount -eq 0) -and ([decimal]$fdAfter.outstandingAmount -eq [decimal]$fdAfter.totalScheduledAmount)) "Reversal restores the recipient record balances"
    $reverseAgain = Invoke-Api $admin 'POST' ("/admin/payments/$rpId/reverse") @{ paymentType = 'RECIPIENT'; reason = 'Again' }
    Assert-True ($reverseAgain.Status -eq 422 -and ($reverseAgain.Text | ConvertFrom-Json).errorCode -eq 'PAYMENT_ALREADY_REVERSED') "Second reversal is rejected (422 PAYMENT_ALREADY_REVERSED)"

    $rDash = (Invoke-Api $recipient 'GET' '/recipient/dashboard').Text | ConvertFrom-Json
    Assert-True ([decimal]$rDash.totalPaid -eq 0 -and [decimal]$rDash.totalOutstanding -gt 0) "Recipient dashboard reflects the reversal"
    $rAccount = (Invoke-Api $recipient 'GET' '/recipient/account').Text | ConvertFrom-Json
    Assert-True ($rAccount.ledger -eq 'RECIPIENT' -and $rAccount.profile.email -eq $recipientEmail) "Recipient account context is scoped to the recipient"

    # ---------------------------------------------------------------- dashboards, reports, statements
    $adminDash = (Invoke-Api $admin 'GET' '/admin/dashboard').Text | ConvertFrom-Json
    Assert-True ($null -ne $adminDash.providerLedger -and $null -ne $adminDash.recipientLedger -and $adminDash.monthlyFlows.Count -eq 12) "Admin dashboard returns both ledgers separately and 12 monthly flow points"
    Assert-True ([decimal]$adminDash.providerLedger.totalPaid -ge 4000.00 -and [decimal]$adminDash.recipientLedger.totalOutstanding -ge 20000.00) "Admin dashboard ledger totals reflect both ledgers"

    $overview = Invoke-Api $admin 'GET' '/admin/reports/overview'
    Assert-True ($overview.Status -eq 200) "Overview report JSON succeeds"
    $ov = $overview.Text | ConvertFrom-Json
    Assert-True ($ov.title -eq 'Financial Overview' -and $ov.subtitle -match 'never netted') "Overview report states the ledgers are never netted"
    $ovCsv = Invoke-Api $admin 'GET' '/admin/reports/overview?format=csv'
    Assert-True ($ovCsv.Status -eq 200 -and $ovCsv.Headers['content-type'] -match 'text/csv' -and $ovCsv.Headers['content-disposition'] -match 'attachment') "Overview report CSV exports as an attachment"
    $ovPdf = Invoke-Api $admin 'GET' '/admin/reports/overview?format=pdf'
    Assert-True ($ovPdf.Status -eq 200 -and $ovPdf.Headers['content-type'] -match 'application/pdf' -and $ovPdf.Bytes.Length -gt 1000 -and [System.Text.Encoding]::ASCII.GetString($ovPdf.Bytes, 0, 5) -eq '%PDF-') "Overview report PDF exports valid PDF bytes"

    $collections = Invoke-Api $admin 'GET' "/admin/reports/collections?from=$effectiveFrom&to=$($today.ToString('yyyy-MM-dd'))"
    Assert-True ($collections.Status -eq 200 -and ($collections.Text -match $ppBody.systemReference)) "Collections report lists the posted provider payment"
    $outstanding = (Invoke-Api $admin 'GET' '/admin/reports/outstanding').Text | ConvertFrom-Json
    Assert-True ($outstanding.rows.Count -ge 2) "Outstanding report lists open records from both ledgers"
    $dueReport = Invoke-Api $admin 'GET' "/admin/reports/due-schedules?from=$effectiveFrom&to=$($today.AddDays(40).ToString('yyyy-MM-dd'))"
    Assert-True ($dueReport.Status -eq 200) "Due schedules report succeeds"
    $badReport = Invoke-Api $admin 'GET' '/admin/reports/overview?format=xlsx'
    Assert-True ($badReport.Status -eq 400 -and ($badReport.Text | ConvertFrom-Json).errorCode -eq 'VALIDATION_ERROR') "Invalid report format returns 400 VALIDATION_ERROR"
    $badRange = Invoke-Api $admin 'GET' "/admin/reports/overview?from=$($today.ToString('yyyy-MM-dd'))&to=$($today.AddDays(-1).ToString('yyyy-MM-dd'))"
    Assert-True ($badRange.Status -eq 400 -and ($badRange.Text | ConvertFrom-Json).fieldErrors[0].field -eq 'from') "Inverted report date range returns a field error on from"

    $providerStatement = Invoke-Api $provider 'GET' '/provider/statements'
    Assert-True ($providerStatement.Status -eq 200) "Provider statement JSON succeeds"
    $ps = $providerStatement.Text | ConvertFrom-Json
    Assert-True ($ps.ledger -eq 'PROVIDER' -and $ps.summary.statementFooter -match 'system-generated record') "Provider statement includes ledger tag and system-generated footer"
    $psCsv = Invoke-Api $provider 'GET' "/provider/statements?format=csv&from=$effectiveFrom&to=$($today.ToString('yyyy-MM-dd'))"
    Assert-True ($psCsv.Status -eq 200 -and $psCsv.Text -match [regex]::Escape($ppBody.systemReference) -and $psCsv.Headers['content-disposition'] -match '\.csv') "Provider statement CSV contains the posted payment reference"
    $psPdf = Invoke-Api $provider 'GET' '/provider/statements?format=pdf'
    Assert-True ($psPdf.Status -eq 200 -and $psPdf.Bytes.Length -gt 1000 -and [System.Text.Encoding]::ASCII.GetString($psPdf.Bytes, 0, 5) -eq '%PDF-') "Provider statement PDF exports valid PDF bytes"
    $recipientStatement = Invoke-Api $recipient 'GET' '/recipient/statements'
    Assert-True ($recipientStatement.Status -eq 200 -and ($recipientStatement.Text | ConvertFrom-Json).ledger -eq 'RECIPIENT') "Recipient statement JSON succeeds for the recipient ledger"
    Assert-True ((Invoke-Api $recipient 'GET' '/provider/statements').Status -eq 403) "Recipient cannot read provider statements (403)"

    # admin schedules + audit trail
    $schedules = Invoke-Api $admin 'GET' '/admin/schedules?ledger=RECIPIENT&status=UPCOMING&size=100'
    Assert-True ($schedules.Status -eq 200) "Admin schedules listing succeeds"
    $audit = (Invoke-Api $admin 'GET' "/admin/audit-logs?action=PAYMENT_REVERSED&entityId=$rpId").Text | ConvertFrom-Json
    Assert-True ([int]$audit.totalElements -eq 1 -and $audit.content[0].metadata.reason -eq 'Live smoke reversal') "Audit trail records the payment reversal with its reason"
    $auditQ = (Invoke-Api $admin 'GET' '/admin/audit-logs?action=PROVIDER_PAYMENT_RECORDED&size=5').Text | ConvertFrom-Json
    Assert-True ([int]$auditQ.totalElements -ge 1) "Audit trail exposes payment-recording entries"

    $settingsList = (Invoke-Api $admin 'GET' '/admin/settings').Text | ConvertFrom-Json
    Assert-True ($settingsList.Count -eq 7) "Admin settings endpoint lists seven settings"

    # ---------------------------------------------------------------- web refresh round-trip
    $beforeRefresh = Get-JarCookie $provider 'lb_refresh'
    $refreshWeb = Invoke-Api $provider 'POST' '/auth/refresh' @{}
    Assert-True ($refreshWeb.Status -eq 200) "Cookie refresh succeeds for the web session"
    $afterRefresh = Get-JarCookie $provider 'lb_refresh'
    Assert-True ($beforeRefresh -and $afterRefresh -and $beforeRefresh.Value -ne $afterRefresh.Value) "Refresh token rotates on every refresh"
    Assert-True ((Invoke-Api $provider 'GET' '/users/me').Status -eq 200) "Session still works after token rotation"

    # ---------------------------------------------------------------- mobile bearer flow (recipient account)
    $mobile = New-Session 'mobile'
    $mobileLogin = Invoke-Api $mobile 'POST' '/auth/login' @{ email = $recipientEmail; password = $memberPassword } -Platform 'mobile' -NoCsrf
    Assert-True ($mobileLogin.Status -eq 200) "Mobile login succeeds with X-Client-Platform: mobile (got $($mobileLogin.Status): $($mobileLogin.Text))"
    $ml = $mobileLogin.Text | ConvertFrom-Json
    Assert-True ($ml.accessToken -and $ml.refreshToken) "Mobile login returns access and refresh tokens in the JSON body"
    Assert-True ($null -eq (Get-JarCookie $mobile 'lb_access') -and $null -eq (Get-JarCookie $mobile 'lb_refresh')) "Mobile login does not set web session cookies"
    $mobileMe = Invoke-Api $mobile 'GET' '/users/me' -Platform 'mobile' -ExtraHeaders @{ Authorization = "Bearer $($ml.accessToken)" }
    Assert-True ($mobileMe.Status -eq 200) "Bearer token authenticates API requests without cookies or CSRF"
    $mobileRefresh = Invoke-Api $mobile 'POST' '/auth/refresh' @{ refreshToken = $ml.refreshToken } -Platform 'mobile' -NoCsrf
    Assert-True ($mobileRefresh.Status -eq 200) "Mobile refresh returns a rotated token pair"
    $mr = $mobileRefresh.Text | ConvertFrom-Json
    Assert-True ($mr.accessToken -and $mr.refreshToken -and $mr.refreshToken -ne $ml.refreshToken) "Mobile refresh rotates the opaque refresh token"
    $mobileWrite = Invoke-Api $mobile 'POST' '/notifications/read-all' $null -Platform 'mobile' -NoCsrf -ExtraHeaders @{ Authorization = "Bearer $($mr.accessToken)" }
    Assert-True ($mobileWrite.Status -eq 200) "Bearer-authenticated write succeeds without a CSRF token"
    $reuse = Invoke-Api $mobile 'POST' '/auth/refresh' @{ refreshToken = $ml.refreshToken } -Platform 'mobile' -NoCsrf
    Assert-True ($reuse.Status -eq 401 -and ($reuse.Text | ConvertFrom-Json).errorCode -eq 'INVALID_REFRESH_TOKEN') "Reusing a rotated refresh token is rejected (401 INVALID_REFRESH_TOKEN)"
    $afterReuse = Invoke-Api $mobile 'POST' '/auth/refresh' @{ refreshToken = $mr.refreshToken } -Platform 'mobile' -NoCsrf
    Assert-True ($afterReuse.Status -eq 401) "Reuse detection revokes the whole token family"

    # ---------------------------------------------------------------- logout
    $logout = Invoke-Api $admin 'POST' '/auth/logout' @{}
    Assert-True ($logout.Status -eq 204) "Admin logout succeeds (204)"
    $afterLogout = Invoke-Api $admin 'GET' '/users/me'
    Assert-True ($afterLogout.Status -eq 401) "Cleared session cannot access protected endpoints after logout"

    # ---------------------------------------------------------------- API docs
    $docs = Invoke-Api $anon 'GET' '/v3/api-docs' -FullUrl 'http://localhost:18080/v3/api-docs'
    Assert-True ($docs.Status -eq 200 -and ($docs.Text -match '/api/v1/auth/login') -and ($docs.Text -match '/api/v1/admin/reports/overview')) "OpenAPI document is served at /v3/api-docs with expected paths"
    $swagger = Invoke-Api $anon 'GET' '/swagger-ui/index.html' -FullUrl 'http://localhost:18080/swagger-ui/index.html'
    Assert-True ($swagger.Status -eq 200) "Swagger UI is served at /swagger-ui/index.html"

    Write-Host ""
    Write-Host "ALL $($script:Passed) LIVE SMOKE ASSERTIONS PASSED"
} catch {
    Write-Host ""
    Write-Host "SMOKE FAILURE: $($_.Exception.Message)"
    if ($_.ScriptStackTrace) { Write-Host $_.ScriptStackTrace }
    exit 1
}
