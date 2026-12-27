<?php
// APK ফাইল পাঠায়। app-download.php?app=আইডি&v=ভার্সন কোড
require_once __DIR__.'/includes/bootstrap.php';
require_once __DIR__.'/includes/appupdate.php';
$data=au_load();
$apps=$data['apps'];
$slug=isset($_GET['app'])?au_slug($_GET['app']):(count($apps)===1?array_key_first($apps):'');
$m=($slug!==''&&isset($apps[$slug]))?$apps[$slug]:null;
$v=(int)($_GET['v']??0);
$file=$m?au_dir().'/'.basename((string)$m['file']):'';
if(!$m||($v!==0&&$v!==(int)$m['versionCode'])||!is_file($file)){
    http_response_code(404);
    header('Content-Type: text/plain; charset=utf-8');
    echo 'APK পাওয়া যায়নি।';
    exit;
}
header('Content-Type: application/vnd.android.package-archive');
header('Content-Length: '.filesize($file));
header('Content-Disposition: attachment; filename="'.$m['slug'].'-'.(int)$m['versionCode'].'.apk"');
header('X-Content-Type-Options: nosniff');
header('Cache-Control: no-cache');
readfile($file);
exit;
