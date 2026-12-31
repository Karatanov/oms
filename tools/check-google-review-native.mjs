import fs from 'node:fs/promises';
import path from 'node:path';
import { Workbook, FileBlob, SpreadsheetFile } from '@oai/artifact-tool';

const root = path.resolve(process.argv[2]);
for (const [file, sheets] of [
    ['OMS Review Procurement.xlsx', ['DB6.3 Initial Contracts', 'AT Work Table']],
    ['OMS Review Payments.xlsx', ['UR III SP Payment Monitoring', 'UR III Payments', 'UR III UAH Payment Dashboard']]
]) {
    const book = await SpreadsheetFile.importXlsx(await FileBlob.load(path.join(root, file)));
    for (const name of sheets) {
        const range = name === 'DB6.3 Initial Contracts' ? 'A1:H6' : name === 'UR III SP Payment Monitoring' ? 'A1:J7' : name === 'UR III Payments' ? 'A1:E7' : 'A1:E4';
        const png = await book.render({sheetName:name,range,format:'png',scale:1});
        await fs.writeFile(path.join(root, name.replace(/[^a-z0-9]/gi,'-') + '.png'), new Uint8Array(await png.arrayBuffer()));
    }
    console.log((await book.inspect({kind:'match',searchTerm:'#REF!|#DIV/0!|#VALUE!|#NAME\\?',options:{useRegex:true,maxResults:10},maxChars:500})).ndjson);
}
