export type JobQuestion = {
  id: number;
  asker: { id: number; name: string };
  content: string;
  createdAt: string;
  answer: string | null;
  answeredAt: string | null;
  deletable: boolean;
};
