param([Parameter(Mandatory)][string]$ServerTemplate,[Parameter(Mandatory)][string]$Calibration,[string]$Java='java',[ValidateSet("earth","shop","travel","war")][string]$Group)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$serverTemplate=Resolve-Path $ServerTemplate
$calibration=Resolve-Path $Calibration
$fixturePlans=@(
    @{Key='earth'; Phases=@('geoEarthSetup','geoEarthRestart'); Cities=@()},
    @{Key='shop'; Phases=@('shopSetup','shopVerify'); Cities=@(@(788886,168,8),@(2950159,264,8))},
    @{Key='travel'; Phases=@('travelSetup','travelVerify','physicalSetup','physicalDeposit','physicalVerify'); Cities=@(@(2950159,328,8),@(792680,392,8),@(3194360,456,8))},
    @{Key='war'; Phases=@('warSetup','warVerify'); Cities=@(@(2950159,328,8),@(792680,360,8),@(3194360,360,24),@(3169070,312,8))}
)
$work=Join-Path $root "build/geography/regression-$([Guid]::NewGuid().ToString('N').Substring(0,8))"
Write-Output "RUN_DIRECTORY=$work"
$failed=$false
foreach($plan in $fixturePlans){
    if($Group -and $plan.Key -ne $Group){continue}
    $server=Join-Path $work $plan.Key
    New-Item -ItemType Directory -Force "$server/mods","$server/world/map_tiles","$server/config/geography" | Out-Null
    Copy-Item "$serverTemplate/eula.txt","$serverTemplate/win_args.txt" $server
    Copy-Item "$serverTemplate/mods/open-parties*.jar","$root/build/libs/historical_nations-12.4.0.jar","$root/build/integration/historical_nations-integration-tests-12.4.0.jar" "$server/mods"
    Copy-Item $calibration "$server/world/map_tiles/calibration.json"
    @('online-mode=false','level-type=minecraft\:flat','view-distance=3','simulation-distance=3','generate-structures=false') | Set-Content "$server/server.properties"
    if($plan.Cities.Count) {
        $records = foreach($city in $plan.Cities){@{id=$city[0];x=$city[1];z=$city[2];radius=4;disabled=$false}}
        ConvertTo-Json -InputObject @($records) | Set-Content -Encoding utf8 "$server/config/geography/overrides.json"
    }
    Push-Location $server
    try{
        foreach($phase in $plan.Phases){
            & $Java '-Xmx2G' '-XX:ActiveProcessorCount=3' '-Dhn.test.socketless=true' "-Dhn.test.phase=$phase" '@win_args.txt' nogui *> "$phase.log"
            $message=Select-String -Path "$phase.log" -SimpleMatch "HN INTEGRATION PASS $phase"
            if($LASTEXITCODE -ne 0 -or !$message){
                Select-String -Path "$phase.log" -Pattern 'INTEGRATION FAIL|Could not load geography' -Context 0,7
                Write-Warning "Test did not pass: $phase ($server)"
                $failed=$true
                break
            }
            $message.Line
        }
    } finally {Pop-Location}
}
if($failed){exit 1}
