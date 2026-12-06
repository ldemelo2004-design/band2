import {test,expect} from '@playwright/test';
function fixture(){const sr=22050,n=sr*3,b=Buffer.alloc(44+n*2);b.write('RIFF',0);b.writeUInt32LE(b.length-8,4);b.write('WAVEfmt ',8);b.writeUInt32LE(16,16);b.writeUInt16LE(1,20);b.writeUInt16LE(1,22);b.writeUInt32LE(sr,24);b.writeUInt32LE(sr*2,28);b.writeUInt16LE(2,32);b.writeUInt16LE(16,34);b.write('data',36);b.writeUInt32LE(n*2,40);for(let i=0;i<n;i++)b.writeInt16LE(Math.round(6500*Math.sin(2*Math.PI*440*i/sr)),44+i*2);return {name:'beat-fixture.wav',mimeType:'audio/wav',buffer:b}}
test('mobile beat -> preset -> export -> save',async({page},info)=>{
 await page.setViewportSize({width:390,height:844});await page.goto('/');
 await page.getByRole('button',{name:'Criar preset'}).click();
 await page.locator('input[type=file]').first().setInputFiles(fixture());
 await expect(page.getByText('beat-fixture.wav',{exact:true})).toBeVisible({timeout:20000});
 await page.getByRole('button',{name:'Gerar presets'}).click();
 await expect(page.getByRole('button',{name:'Lead claro'})).toBeVisible();
 await expect(page.locator('.preset-list button')).toHaveCount(5);
 await page.locator('.effect summary').first().click();
 await expect(page.getByText('Reduz graves que podem disputar espaço com baixo e bumbo.')).toBeVisible();
 const dl=page.waitForEvent('download');await page.getByRole('button',{name:'Exportar preset'}).click();expect((await dl).suggestedFilename()).toContain('.band2preset');
 await page.getByRole('button',{name:'Salvar',exact:true}).click();
 await expect(page.locator('footer')).toContainText('Concluído');
 await page.screenshot({path:info.outputPath('mobile-preset.png'),fullPage:true});
 await page.getByRole('button',{name:'Biblioteca',exact:true}).click();
 await expect(page.getByText('Lead claro',{exact:true})).toBeVisible();
});
test('desktop studio and IA entry',async({page},info)=>{await page.setViewportSize({width:1440,height:900});await page.goto('/');await page.screenshot({path:info.outputPath('desktop-home.png'),fullPage:true});await page.getByRole('button',{name:'Studio',exact:true}).click();await expect(page.getByRole('heading',{name:'Da voz à música.'})).toBeVisible();await page.getByRole('button',{name:'Intelligence',exact:true}).click();await expect(page.getByRole('button',{name:'Preparar IA'})).toBeVisible();await expect(page.getByRole('button',{name:'Enviar',exact:true})).toBeDisabled();});
