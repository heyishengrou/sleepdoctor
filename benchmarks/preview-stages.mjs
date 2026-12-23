import assert from 'node:assert/strict';
// Development-only preview. See docs/v0.8-sleep.md for the isolated browser runner setup.
import {chromium} from '../.local/ui-test/node_modules/playwright-core/index.mjs';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
import {existsSync} from 'node:fs';
const path=resolve('docs/prototypes/sleep-stages.html');
const browser=await chromium.launch({
  executablePath:process.env.BROWSER_BIN || ['C:/Program Files/Google/Chrome/Application/chrome.exe','C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'].find(p=>existsSync(p)),
  headless:true,args:['--disable-background-networking','--disable-extensions']
});
try {
  for(const width of [320,375,430,736]){
    const page=await browser.newPage({colorScheme:width===375||width===736?'light':'dark',viewport:{width,height:850}});
    const errors=[];
    page.on('pageerror',error=>errors.push(error.message));
    page.on('request',req=>{if(!req.url().startsWith('file:'))errors.push('External request');});
    await page.goto(pathToFileURL(path).href);
    const dom=s=>page.locator('#sd-eight '+s);
    const content=async s=>(await dom(s).textContent()).replace(/\s/g,'');
    const inspect=async id=>{
      const defects=await page.evaluate(()=>{
        const el=document.querySelector('#sd-eight');
        const clipped=[...el.querySelectorAll('.row,.scale,.note,.metrics,.night,.pick,.cycles,.label,.sum,button,.marker span,.detail')].filter(n=>{
          if(!n.getClientRects().length)return false;
          const box=n.getBoundingClientRect();
          return box.x < -1 || box.right > window.innerWidth+1 || (n.className!=='scale'&&n.className!=='row'&&n.scrollWidth-n.clientWidth>2);
        }).map(n=>n.className+' '+n.textContent.slice(0,18));
        const dates=[...el.querySelectorAll('.scale span')].filter(x=>x.offsetWidth).map(x=>x.getBoundingClientRect());
        if(dates.some(d=>d.height>22))clipped.push('wrapped time');
        if(dates.some((d,i)=>i>0&&d.left<dates[i-1].right))clipped.push('axis ticks overlap');
        return clipped;
      });
      assert.deepEqual(defects,[],width+' '+id+' clipped: '+defects);
      await dom('.night').screenshot({path:'.local/ui-test/'+width+'-'+id+'.png'});
    };
    await inspect('wear');
    assert.match(await content('.metrics'),/23:18.*7时24分.*5个/);
    assert.equal(await dom('.cycles button').count(),5);
    assert.match(await content('.detail'),/深睡23:42–00:22/);
    await dom('.next').click();assert.match(await content('.detail'),/浅睡/);
    await dom('.prev').click();assert.match(await content('.detail'),/深睡/);
    await dom('.cycles button').nth(2).click();assert.match(await content('.detail'),/02:26浅睡/);
    await dom('.scrub').focus();
    await page.keyboard.press('Home');assert.match(await content('.detail'),/23:00清醒/);
    await page.keyboard.press('End');assert.match(await content('.detail'),/06:59清醒/);
    await dom('.plot').click({position:{x:1,y:50}});assert.match(await content('.detail'),/清醒/);
    await dom('[data-case="gap"]').click();
    await inspect('gap');
    assert.match(await content('.metrics'),/6时39分.*45分/);
    assert.match(await content('.detail'),/缺测02:46–03:31/);
    assert.equal(await dom('.cycles').isVisible(),false);
    assert.equal(await dom('.join').count(),18);
    await dom('[data-case="phone"]').click();
    await inspect('phone');
    assert.match(await content('.metrics'),/7时35分.*入睡时间—.*暂无/);
    assert.equal(await dom('.join').count(),0);
    assert.match(await content('.detail'),/疑似鼾声/);
    assert.doesNotMatch(await content('.panel'),/深睡|浅睡|REM/);
    await dom('[data-case="wear"]').click();
    assert.match(await content('.detail'),/深睡/);
    assert.deepEqual(errors,[]);
    console.log('PASS',width,'scenarios, intervals, onset, 5 group links, keyboard, chart and offline layout');
    await page.close();
  }
} finally {await browser.close()}
