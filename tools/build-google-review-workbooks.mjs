// Run a copy of this builder from a conversation-specific directory whose
// node_modules junction points only to the bundled artifact-tool runtime.
import fs from 'node:fs/promises';
import path from 'node:path';
import { Workbook, SpreadsheetFile } from '@oai/artifact-tool';

const output = path.resolve(process.argv[2] || 'outputs/oms-google-review');
await fs.mkdir(output, { recursive: true });
const procurement = Workbook.create();
const payments = Workbook.create();
const contractHeaders = ['Source ID', 'Procurement ID', 'Sub-Project ID', 'Batch ID', 'Oblast ID', 'Type', 'Sub-Project Name (ukr)', 'Sub-Project Name (eng)',
    'Promotor Name', 'FB Name', 'Procurement Method', 'Procurement Status', 'Number of attempt for tender procedure',
    'PIG violations (if any)', 'Prozorro reference', 'Contract Date', 'Contract end date', 'Actualised contract end date',
    'Contractor ID', 'Contractor Name eng', 'Contractor Name ukr', 'Contract Reference No.', 'Contract amount, UAH with VAT',
    'Contract amount, UAH without VAT', 'DREAM co-financing (%)', 'Estimated amount and Financing (EIB financing, UAH)',
    'Real local co-financing according to contract (%)', 'Real EIB financing according contract data (UAH)', 'Bank guarantee', 'Link to Contracts', 'Comments (if any)'];
const monitorHeaders = ['ID', 'Total Investment Cost, UAH', 'Investment Cost, UAH (excl. local co-financing)', 'Local co-financing, UAH',
    'Amount paid + in progress, Total UAH', 'Amount paid, Total UAH', 'Remaining payment under SP, UAH', 'EIB share planned, %', 'EIB share factual, %', 'EIB share compliance'];
const types = [['W', 100000, 80000, 20000], ['TS', 2000, 1600, 400], ['CSC', 3000, 2400, 600]];
// POI's OOXML reader requires numeric Excel dates, not exported t="d" cells.
// These remain typed numeric dates with yyyy-mm-dd display, never text dates.
const day = text => (Date.parse(text + 'T00:00:00Z') - Date.UTC(1899, 11, 30)) / 86400000;

function table(book, name, headers, rows) {
    const sheet = book.worksheets.add(name);
    sheet.showGridLines = false;
    sheet.getRange('A1').values = [['OMS verification demo — synthetic data only']];
    sheet.getRange('A1:H1').format.font = { name: 'Arial', size: 14, bold: true, color: '#20364D' };
    sheet.getRange('A1:H1').format.rowHeight = 26;
    sheet.getRangeByIndexes(2, 0, 1, headers.length).values = [headers];
    sheet.getRangeByIndexes(3, 0, rows.length, headers.length).values = rows;
    const all = sheet.getRangeByIndexes(2, 0, rows.length + 1, headers.length);
    all.format.font = { name: 'Arial', size: 10, color: '#20364D' };
    all.format.verticalAlignment = 'center';
    all.format.columnWidth = 22;
    all.format.rowHeight = 26;
    const head = sheet.getRangeByIndexes(2, 0, 1, headers.length);
    head.format.fill = '#E8EDF2';
    head.format.font = { name: 'Arial', size: 10, bold: true, color: '#20364D' };
    head.format.wrapText = true;
    head.format.rowHeight = 82;
    head.format.horizontalAlignment = 'center';
    sheet.getRangeByIndexes(3, 0, rows.length, headers.length).setNumberFormat('#,##0.00');
    sheet.getRangeByIndexes(3, 0, rows.length, 1).setNumberFormat('@');
    if (headers.length > 10) sheet.freezePanes.freezeColumns(1);
    sheet.freezePanes.freezeRows(3);
    return sheet;
}

const contracts = table(procurement, 'DB6.3 Initial Contracts', contractHeaders, types.map(([type, amount, eib]) => [
    `DM08_01_${type}$1`, `DEMO-${type}-01`, 'DM08_01', 8, 'Kyiv', type, 'Демонстраційний субпроєкт', 'Demonstration subproject',
    'Demo municipality', 'Демонстраційна громада', 'Відкриті торги / Open tender', 'Договір укладено / Contract signed', 1,
    'Немає / None', null, day('2026-01-01'), day('2026-12-31'), day('2026-12-31'), `DEMO-${type}`, 'Demo contractor', 'Демонстраційний підрядник',
    `DEMO-${type}-2026`, amount, amount / 1.2, 20, eib, 20, eib, 0, `https://example.org/demo-contract-${type.toLowerCase()}`, 'Synthetic fixture; not a real contract'
]));
contracts.getRange('D4:D6').setNumberFormat('0');
contracts.getRange('M4:M6').setNumberFormat('0');
contracts.getRange('P4:R6').setNumberFormat('yyyy-mm-dd');
contracts.getRange('G3:L6').format.columnWidth = 30;
contracts.getRange('T3:V6').format.columnWidth = 30;
contracts.getRange('AD3:AE6').format.columnWidth = 48;
contracts.getRange('AD4:AD6').format.font = { color: '#1765A5' };
table(procurement, 'AT Work Table', ['Sub-Project ID', 'Total Investment Cost, EUR (excl. local co-financing)', 'Total Investment Cost, UAH (excl. local co-financing)'], [['DM08_01', 1680, 84000]]);

const monitor = table(payments, 'UR III SP Payment Monitoring', monitorHeaders, [
    ['DM08_01', 105000, 84000, 21000, 22000, 21000, 63000, 80, 80, 'OK'],
    ['DM08_01_W', null, null, null, 21000, 20000, null, null, null, null],
    ['DM08_01_TS', null, null, null, 400, 400, null, null, null, null],
    ['DM08_01_CSC', null, null, null, 600, 600, null, null, null, null]
]);
monitor.getRange('B3:G7').format.columnWidth = 25;
monitor.getRange('H4:I7').setNumberFormat('0.00"%"');
const transactions = table(payments, 'UR III Payments', ['ID', 'Date', 'Batch', 'Amount, UAH', 'Estimated amount, EUR'], [
    ['DM08_01_W', day('2026-01-05'), 8, 10000, 200], ['DM08_01_W', day('2026-02-05'), 8, 10000, 200],
    ['DM08_01_TS', day('2026-01-10'), 8, 400, 8], ['DM08_01_CSC', day('2026-02-10'), 8, 600, 12]
]);
transactions.getRange('B4:B7').setNumberFormat('yyyy-mm-dd');
transactions.getRange('C4:C7').setNumberFormat('0');
const dashboard = table(payments, 'UR III UAH Payment Dashboard', ['Description', 'Subprojects', 'Works, UAH', 'Services, UAH', 'Amount paid, Total UAH'], [['Synthetic payment totals', 1, 20000, 1000, null]]);
dashboard.getRange('E4').formulas = [["=SUM('UR III Payments'!D4:D7)"]];
dashboard.getRange('B4').setNumberFormat('0');

for (const [book, filename] of [[procurement, 'OMS Review Procurement.xlsx'], [payments, 'OMS Review Payments.xlsx']]) {
    book.recalculate();
    console.log((await book.inspect({kind:'match', searchTerm:'#REF!|#DIV/0!|#VALUE!|#NAME\\?|#NUM!', options:{useRegex:true,maxResults:10}, maxChars:1200})).ndjson);
    console.log((await book.inspect({kind:'table',range:filename.includes('Payments') ? "'UR III UAH Payment Dashboard'!A3:E4" : "'AT Work Table'!A3:C4",include:'values,formulas',maxChars:1500})).ndjson);
    const sheetNames = book === procurement ? ['DB6.3 Initial Contracts', 'AT Work Table']
        : ['UR III SP Payment Monitoring', 'UR III Payments', 'UR III UAH Payment Dashboard'];
    for (const name of sheetNames) {
        const sheet = book.worksheets.getItem(name);
        const range = sheet.name === 'DB6.3 Initial Contracts' ? 'A1:H6' : sheet.name === 'UR III SP Payment Monitoring' ? 'A1:J7' : sheet.name === 'UR III Payments' ? 'A1:E7' : 'A1:E4';
        const preview = await book.render({sheetName:sheet.name,range,scale:1,format:'png'});
        await fs.writeFile(path.join(output, sheet.name.replace(/[^A-Za-z0-9]/g,'-') + '.png'), new Uint8Array(await preview.arrayBuffer()));
    }
    await (await SpreadsheetFile.exportXlsx(book)).save(path.join(output, filename));
}
console.log('Synthetic controls: 3 contracts; gross 105000 UAH; EIB 84000 UAH / 1680 EUR; 4 payments 21000 UAH / 420 EUR.');
