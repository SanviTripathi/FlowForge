import { TaskTypeDefinition } from '../types/catalog';

export const TASK_CATALOG: TaskTypeDefinition[] = [
  {
    id: 'tpl-csv-upload',
    name: 'CSV File Input',
    type: 'extract',
    category: 'Ingestion',
    description:
      'Streams the uploaded CSV file selected when a workflow run starts. The CSV header defines the schema dynamically; zero-row header-only files are supported.',
    defaultConfig: {
      endpoint: 'local://upload',
    },
    sampleCodeSnippet: `{"endpoint": "local://upload"}`,
  },
  {
    id: 'tpl-xlsx-upload',
    name: 'Excel (.xlsx) Input',
    type: 'xlsx',
    category: 'Ingestion',
    description:
      'Streams rows from a selected .xlsx OOXML workbook sheet. Supports sheet selection by sheetName or sheetIndex and configurable headerRow.',
    defaultConfig: {
      endpoint: 'local://upload',
      sheetIndex: 1,
      headerRow: 1,
    },
    sampleCodeSnippet: `{"endpoint": "local://upload", "sheetIndex": 1, "headerRow": 1}`,
  },
  {
    id: 'tpl-validate-schema',
    name: 'Configurable CSV Validation',
    type: 'validate',
    category: 'Validation',
    description:
      'Applies workflow-defined validation rules (required, number, integer, positiveNumber, min, max, minLength, maxLength, matches, oneOf, email, date) to arbitrary columns. Choose reject or fail policy.',
    defaultConfig: {
      onInvalidRow: 'reject',
      rules: [],
    },
    sampleCodeSnippet: `[{"operation":"required","column":"record_id"},{"operation":"min","column":"score","value":0}]`,
  },
  {
    id: 'tpl-csv-transform',
    name: 'Generic Row Transformation',
    type: 'transform',
    category: 'Compute & Transform',
    description:
      'Applies configurable row and schema transformations: uppercase, lowercase, trim, copy, rename, select/reorder, default, cast, filter, and safe derive expressions (concat, add, sub, mul, div, coalesce).',
    defaultConfig: {
      rules: [],
    },
    sampleCodeSnippet: `[{"operation":"trim","column":"name"},{"operation":"derive","target":"full","expression":"concat(first, ' ', last)"}]`,
  },
  {
    id: 'tpl-load-warehouse',
    name: 'Local CSV Output',
    type: 'load',
    category: 'Storage & Export',
    description:
      'Streams dependency records (including joined multi-branch outputs) into a run-specific CSV file under the local outputs directory.',
    defaultConfig: {
      endpoint: 'local://outputs',
    },
    sampleCodeSnippet: `{"endpoint": "local://outputs"}`,
  },
  {
    id: 'tpl-http-request',
    name: 'HTTP Request',
    type: 'http',
    category: 'Integration',
    description:
      'Issues a configured HTTP request with timeoutMs, retries, and SSRF protection, publishing response status, content type, headers, and body to downstream tasks.',
    defaultConfig: {
      url: 'https://httpbin.org/get',
      method: 'GET',
      headers: {},
      queryParams: {},
      timeoutMs: 5000,
      retries: 0,
      retryDelayMs: 250,
    },
    sampleCodeSnippet: `{"url":"https://httpbin.org/get","method":"GET","headers":{},"queryParams":{},"timeoutMs":5000,"retries":0}`,
  },
];

export const SUPPORTED_TEMPLATE_IDS = new Set(TASK_CATALOG.map((template) => template.id));
