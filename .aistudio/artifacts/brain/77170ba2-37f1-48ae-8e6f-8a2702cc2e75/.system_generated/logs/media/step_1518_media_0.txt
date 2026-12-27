<?php
if(!defined('APP_DEPTH'))define('APP_DEPTH',1);
require_once __DIR__.'/../includes/bootstrap.php';
require_once __DIR__.'/../includes/admin_layout.php';
require_admin();
require_once __DIR__.'/../includes/van.php';
require_once __DIR__.'/../includes/appupdate.php';
if(admin_scope()!=='main'){ header('Location: van.php'); exit; }

$msg='';$msgType='ok';
if($_SERVER['REQUEST_METHOD']==='POST'){
    check_csrf();
    $act=(string)($_POST['action']??'');
    $data=au_load();
    $apps=$data['apps'];
    if($act==='delete'){
        $slug=au_slug($_POST['slug']??'');
        if(isset($apps[$slug])){
            $f=au_dir().'/'.basename((string)$apps[$slug]['file']);
            if(is_file($f))unlink($f);
            unset($apps[$slug]);
            au_save(['apps'=>$apps]);
            $msg='অ্যাপ মুছে ফেলা হয়েছে।';
        }
    } elseif($act==='edit'){
        $oldSlug=au_slug($_POST['slug']??'');
        $cur=$apps[$oldSlug]??null;
        $name=trim((string)($_POST['name']??''));
        $newSlug=au_slug($_POST['appid']??'',$name);
        $vname=trim((string)($_POST['versionName']??''));
        $notes=trim((string)($_POST['notes']??''));
        $codeIn=(int)($_POST['versionCode']??0);
        $newCode=$cur?(int)$cur['versionCode']:0;
        if($cur&&$codeIn!==(int)$cur['versionCode']) $newCode=$codeIn;
        if(!$cur){ $msg='অ্যাপ পাওয়া যায়নি।'; $msgType='error'; }
        elseif($name===''||mb_strlen($name)>60){ $msg='অ্যাপের নাম লিখুন (৬০ অক্ষরের মধ্যে)।'; $msgType='error'; }
        elseif($newSlug!==$oldSlug&&isset($apps[$newSlug])){ $msg='এই অ্যাপ আইডি অন্য একটি অ্যাপে ব্যবহার হচ্ছে। অন্য আইডি দিন।'; $msgType='error'; }
        elseif($newCode<1||$newCode>2000000000){ $msg='ভার্সন কোড ১ বা তার বেশি হতে হবে।'; $msgType='error'; }
        else{
            $dir=au_dir();
            $oldFile=$dir.'/'.basename((string)$cur['file']);
            $newFileName=$newSlug.'-'.$newCode.'.apk';
            $cur['versionCode']=$newCode;
            $newFile=$dir.'/'.$newFileName;
            if($newFileName!==basename((string)$cur['file'])){
                if(is_file($oldFile))rename($oldFile,$newFile);
            }
            unset($apps[$oldSlug]);
            $cur['slug']=$newSlug;
            $cur['name']=$name;
            $cur['file']=$newFileName;
            if($vname!=='')$cur['versionName']=$vname;
            $cur['notes']=$notes;
            $apps[$newSlug]=$cur;
            au_catalog_sync($apps,$newSlug,false);
            au_save(['apps'=>$apps]);
            $msg='"'.$name.'" এর তথ্য সংরক্ষণ হয়েছে। ভার্সন কোড এখন '.$newCode.' (পরের আপলোড হবে '.($newCode+1).')। আপডেট ঠিকানা: app-update.php?app='.$newSlug;
        }
    } elseif($act==='publish'){
        $name=trim((string)($_POST['name']??''));
        $slug=au_slug($_POST['appid']??'',$name);
        $vname=trim((string)($_POST['versionName']??''));
        $notes=trim((string)($_POST['notes']??''));
        $description=trim((string)($_POST['description']??''));
        $cat=(string)($_POST['category']??'Tools'); if(!in_array($cat,categories(),true))$cat='Tools';
        $paid=($_POST['pricing']??'free')==='paid';
        $price=(int)($_POST['price']??0);
        $dlUrl=trim((string)($_POST['download_url']??''));
        $shareUrl=trim((string)($_POST['share_url']??''));
        $f=$_FILES['apk']??null;
        $cur=$apps[$slug]??null;
        $code=$cur?((int)$cur['versionCode']+1):1;
        if($name===''||mb_strlen($name)>60){ $msg='অ্যাপের নাম লিখুন (৬০ অক্ষরের মধ্যে)।'; $msgType='error'; }
        elseif($paid&&$price<1){ $msg='দাম আছে বলে নির্বাচন করলে দাম লিখুন।'; $msgType='error'; }
        elseif($dlUrl!==''&&!is_https_url($dlUrl)){ $msg='ডাউনলোড লিংক https:// দিয়ে শুরু হতে হবে।'; $msgType='error'; }
        elseif($shareUrl!==''&&!is_https_url($shareUrl)){ $msg='শেয়ার লিংক https:// দিয়ে শুরু হতে হবে।'; $msgType='error'; }
        elseif(!$f||$f['error']!==UPLOAD_ERR_OK){ $msg='APK আপলোড হয়নি। ফাইলের আকার সীমার মধ্যে আছে কিনা দেখুন।'; $msgType='error'; }
        elseif(strtolower(pathinfo((string)$f['name'],PATHINFO_EXTENSION))!=='apk'){ $msg='শুধু .apk ফাইল দিন।'; $msgType='error'; }
        elseif(file_get_contents($f['tmp_name'],false,null,0,2)!=='PK'){ $msg='ফাইলটি APK নয়।'; $msgType='error'; }
        else{
            $dir=au_dir();
            $file=$slug.'-'.$code.'.apk';
            if($cur&&is_file($dir.'/'.basename((string)$cur['file'])))unlink($dir.'/'.basename((string)$cur['file']));
            if(move_uploaded_file($f['tmp_name'],$dir.'/'.$file)){
                $apps[$slug]=['slug'=>$slug,'name'=>$name,'versionCode'=>$code,
                    'versionName'=>$vname!==''?$vname:('1.0.'.$code),'notes'=>$notes,'file'=>$file,
                    'sizeBytes'=>filesize($dir.'/'.$file),'sha256'=>hash_file('sha256',$dir.'/'.$file),
                    'uploadedAt'=>date('Y-m-d H:i:s')];
                au_catalog_sync($apps,$slug,true);
                $cover=save_image('cover','covers',true);
                $shots=save_screenshots('screenshots',8);
                au_catalog_details((int)($apps[$slug]['catalog_id']??0),['category'=>$cat,'description'=>$description,'paid'=>$paid,'price'=>$price,'download_url'=>$dlUrl,'share_url'=>$shareUrl],$cover,$shots);
                au_save(['apps'=>$apps]);
                $msg='"'.$name.'" ভার্সন '.$code.' প্রকাশ হয়েছে। অ্যাপ স্টোরেও নতুন ভার্সন বসেছে, আগের APK সরানো হয়েছে।';
            } else { $msg='ফাইল সংরক্ষণ করা যায়নি।'; $msgType='error'; }
        }
    }
    if($msg!==''){ $data=au_load(); $apps=$data['apps']; }
}

$apps=au_load()['apps'];
admin_head('অ্যাপ আপডেট');
?>
<?php if($msg):?><div class="notice <?=$msgType?>"><?=e($msg)?></div><?php endif;?>

<section class="gcard" style="padding:18px;margin-bottom:16px">
  <h2 style="margin:0 0 6px">অ্যাপ প্রকাশ ও আপডেট</h2>
  <p class="muted">একই অ্যাপ আইডি বা একই নাম দিয়ে আবার দিলে ভার্সন কোড ১ বাড়বে, পুরনো APK সরবে, আর অ্যাপ স্টোরেও নতুন ভার্সন বসবে। অ্যাপ নতুন হলে ভার্সন কোড ১ হবে। যেখানে * আছে সেটি লাগবে।</p>
  <form method="post" enctype="multipart/form-data" style="display:grid;gap:10px;max-width:560px">
    <input type="hidden" name="csrf" value="<?=e(csrf_token())?>"><input type="hidden" name="action" value="publish">
    <label>অ্যাপের নাম *<input name="name" required maxlength="60" placeholder="যেমন: টেস্ট অ্যাপ"></label>
    <label>অ্যাপ আইডি (ইংরেজি, ঐচ্ছিক)<input name="appid" maxlength="40" placeholder="যেমন: test-app"></label>
    <label>ক্যাটাগরি<select name="category"><?php foreach(categories() as $c):?><option value="<?=e($c)?>"><?=e($c)?></option><?php endforeach;?></select></label>
    <label>ভার্সনের নাম (যেমন 1.0.5)<input name="versionName" maxlength="40"></label>
    <label>বিবরণ<textarea name="description" rows="3" maxlength="2000"></textarea></label>
    <label>কী বদলেছে (আপডেটের নোট)<textarea name="notes" rows="2" maxlength="500"></textarea></label>
    <label>দাম<select name="pricing"><option value="free">বিনামূল্যে</option><option value="paid">দাম আছে</option></select></label>
    <label>দাম (টাকা, শুধু দাম থাকলে)<input type="number" name="price" min="0" step="1"></label>
    <label>বড় অ্যাপের ডাউনলোড লিংক (https, ঐচ্ছিক)<input name="download_url" maxlength="500"></label>
    <label>শেয়ার লিংক (https, ঐচ্ছিক)<input name="share_url" maxlength="500"></label>
    <label>অ্যাপের আইকন (ছবি, ঐচ্ছিক)<input type="file" name="cover" accept="image/*"></label>
    <label>স্ক্রিনশট (সর্বোচ্চ ৮টি, ঐচ্ছিক)<input type="file" name="screenshots[]" accept="image/*" multiple></label>
    <label>APK ফাইল *<input type="file" name="apk" accept=".apk" required></label>
    <button class="btn" type="submit" onclick="return confirm('প্রকাশ করবেন?')">প্রকাশ করুন</button>
  </form>
</section>

<section class="gcard" style="padding:18px;margin-bottom:16px">
  <h2 style="margin:0 0 10px">প্রকাশিত অ্যাপ</h2>
  <p><a class="btn-ghost btn-sm" href="<?=e(au_site_url('app-store.php'))?>" target="_blank">অ্যাপ স্টোর দেখুন</a></p>
  <?php if(!$apps):?><p class="empty">এখনো কোনো অ্যাপ প্রকাশ হয়নি।</p><?php else:?>
  <div class="table-wrap"><table>
    <tr><th>অ্যাপ</th><th>ভার্সন</th><th>আপডেট ঠিকানা (অ্যাপে বসান)</th><th>কাজ</th></tr>
    <?php foreach($apps as $slug=>$m):?>
    <tr>
      <td><b><?=e($m['name'])?></b><br><small class="muted"><?=e($slug)?></small></td>
      <td><?=e($m['versionName'])?> (কোড <?=(int)$m['versionCode']?>)<br><small class="muted"><?=number_format(((int)$m['sizeBytes'])/1048576,2)?> MB</small></td>
      <td><small><?=e(au_site_url('app-update.php?app='.$slug))?></small></td>
      <td>
        <details>
          <summary class="btn-ghost btn-sm" style="display:inline-block;cursor:pointer">এডিট</summary>
          <form method="post" style="display:grid;gap:8px;margin-top:10px">
            <input type="hidden" name="csrf" value="<?=e(csrf_token())?>"><input type="hidden" name="action" value="edit"><input type="hidden" name="slug" value="<?=e($slug)?>">
            <label>অ্যাপের নাম<input name="name" required maxlength="60" value="<?=e($m['name'])?>"></label>
            <label>অ্যাপ আইডি<input name="appid" maxlength="40" value="<?=e($slug)?>"></label>
            <label>ভার্সন কোড <span class="muted">(APK বানানোর সময় অ্যাপে যে কোড দিয়েছেন, ঠিক সেটিই লিখুন)</span><input type="number" name="versionCode" min="1" required value="<?=(int)$m['versionCode']?>"></label>
            <p class="muted" style="font-size:12px">সতর্কতা: কোড কমালে যেসব ফোনে বেশি কোডের অ্যাপ আছে, সেগুলো আর আপডেট পাবে না।</p>
            <label>ভার্সনের নাম<input name="versionName" maxlength="30" value="<?=e($m['versionName'])?>"></label>
            <label>কী বদলেছে<textarea name="notes" rows="2" maxlength="500"><?=e((string)$m['notes'])?></textarea></label>
            <button class="btn btn-sm" type="submit">সংরক্ষণ</button>
          </form>
        </details>
        <form method="post" class="inline" onsubmit="return confirm('অ্যাপটি মুছবেন?')" style="margin-top:8px"><input type="hidden" name="csrf" value="<?=e(csrf_token())?>"><input type="hidden" name="action" value="delete"><input type="hidden" name="slug" value="<?=e($slug)?>"><button class="btn-danger btn-sm" type="submit">মুছুন</button></form>
      </td>
    </tr>
    <?php endforeach;?>
  </table></div>
  <?php endif;?>
</section>
<?php admin_foot();
