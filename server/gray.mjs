import {createServer} from 'node:http';
import {readFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {resolve, dirname, join} from 'node:path';
import {fileURLToPath} from 'node:url';

const root = dirname(fileURLToPath(import.meta.url));
export const host = '127.0.0.1';
export const port = 18435;

// Pin one immutable release in memory. A partially copied update must never be served.
export function serve(directory, listenPort = port) {
  const version = JSON.parse(readFileSync(join(directory, 'version.json'), 'utf8').replace(/^\uFEFF/, ''));
  const {versionCode,versionName,packageName,sha256,bytes} = version;
  if (!Number.isSafeInteger(versionCode) || versionCode <= 0 ||
      !Number.isSafeInteger(bytes) || bytes <= 0 || bytes > 100000000 ||
      !/^[a-zA-Z0-9.-]{1,48}$/.test(versionName) || packageName !== 'dev.sleepdoctor.app.gray')
    throw new Error('Invalid gray release');
  const apk = readFileSync(join(directory, 'sleepDoctor-' + versionName + '.apk'));
  if (bytes !== apk.length || sha256 !== createHash('sha256').update(apk).digest('hex'))
    throw new Error('Release checksum mismatch');
  const page = `<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>sleepDoctor · 本地灰测</title>
<style>body{background:#091422;color:#eaf3fa;max-width:38rem;margin:12vh auto;padding:0 6%;font:17px/1.8 system-ui}
strong{color:#96e8d1}h1{font:italic 42px Georgia}a{display:inline-block;background:#96e8d1;color:#091422;padding:12px 28px;border-radius:38px;font-weight:600;text-decoration:none}
code{overflow-wrap:anywhere;color:#a1b6c9;font-size:14px}</style>
<strong>☾　ANDROID · 本地灰测</strong><h1>sleepDoctor</h1>
<p>版本 ${versionName} · 构建 ${versionCode} · Android 8.0 及以上</p>
<p>锁屏监测、疑似鼾声与夜间人声统计。声音仅在本机处理。结果不用于医疗诊断。</p>
${versionCode >= 6 ? '<p>夜间报告新增整机电量曲线、电池温度和采集情况。电量变化包含系统与其他应用用电。可在“设置”关闭记录，历史数据仅保存在本机。</p><p>升级前请结束监测，直接覆盖安装以保留日历、打卡和声音片段。</p>' :
versionCode >= 5 ? '<p>新增日历、晨起打卡、7 天与 30 天趋势。开始监测前勾选保存片段，即可在报告里回听和删除。选择识别模型和检查更新已移到“设置”。</p>' :
versionCode >= 4 ? '<p>默认使用 YAMNet。点击首页“识别模型”可试用 CED-tiny，实验模式可能更耗电。</p>' : ''}
<a href="/sleepDoctor.apk" download>下载 APK　${(bytes / 1000000).toFixed(1)} MB</a>
<p>灰测包可与开发版共存。升级时请先结束监测。<br><code>SHA-256　${sha256}</code></p></html>`;
  const routes = new Map([
    ['/', ['text/html; charset=utf-8', Buffer.from(page)]],
    ['/version.json', ['application/json', Buffer.from(JSON.stringify({packageName,versionCode,versionName,sha256,bytes}))]],
    ['/sleepDoctor.apk', ['application/vnd.android.package-archive', apk]]
  ]);
  return createServer({requestTimeout:10000,headersTimeout:5000}, (req, res) => {
    res.setHeader('Cache-Control','no-store');
    res.setHeader('X-Content-Type-Options','nosniff');
    res.setHeader('Content-Security-Policy',"default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'");
    const activePort = req.socket.localPort;
    if (![host,'localhost'].some(h=>req.headers.host===h+':'+activePort)) return res.writeHead(403).end();
    if (!['GET','HEAD'].includes(req.method)) return res.writeHead(405).end();
    const resource = routes.get(req.url);
    if (!resource) return res.writeHead(404).end();
    const [type,data] = resource;
    if (data === apk) res.setHeader('Content-Disposition','attachment; filename="sleepDoctor-'+versionName+'.apk"');
    res.writeHead(200, {'Content-Type':type,'Content-Length':data.length});
    res.end(req.method==='HEAD'?undefined:data);
  }).listen(listenPort, host);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  serve(join(root,'../dist/gray')).on('listening',()=>console.log('http://'+host+':'+port+'/'));
}
