import { TaskType } from './workflow';

export interface TaskTypeDefinition {
  id: string;
  name: string;
  type: TaskType;
  category: 'Ingestion' | 'Compute & Transform' | 'Validation' | 'Storage & Export' | 'Integration';
  description: string;
  defaultConfig: Record<string, unknown>;
  sampleCodeSnippet: string;
}
