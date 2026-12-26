import type { paths } from './schema';

export type Method = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';

type OperationOf<M extends Method, P extends keyof paths> = NonNullable<paths[P][Lowercase<M>]>;

export type PathOf<M extends Method> = {
  [P in keyof paths]: [OperationOf<M, P>] extends [never] ? never : P;
}[keyof paths];

type ParametersOf<M extends Method, P extends PathOf<M>> =
  OperationOf<M, P> extends { parameters: infer Parameters } ? Parameters : never;

type PathValues<M extends Method, P extends PathOf<M>> =
  ParametersOf<M, P> extends { path: infer Values } ? Values : undefined;

type QueryKeyOf<M extends Method, P extends PathOf<M>> =
  ParametersOf<M, P> extends { query?: infer Query }
    ? [NonNullable<Query>] extends [never]
      ? never
      : keyof NonNullable<Query>
    : never;

export type QueryValues<P extends PathOf<'GET'>> = {
  readonly [K in QueryKeyOf<'GET', P>]?: string;
};

type JsonOrForm<RequestBody> = RequestBody extends { content: { 'application/json': infer Body } }
  ? Body
  : RequestBody extends { content: { 'multipart/form-data': unknown } }
    ? FormData
    : undefined;

type BodyOf<M extends Method, P extends PathOf<M>> =
  OperationOf<M, P> extends { requestBody: infer RequestBody }
    ? JsonOrForm<RequestBody>
    : OperationOf<M, P> extends { requestBody?: infer RequestBody }
      ? JsonOrForm<NonNullable<RequestBody>> | undefined
      : undefined;

type ContentOf<Response> = Response extends { content: { '*/*': infer Body } } ? Body : never;

export type ResultOf<M extends Method, P extends PathOf<M>> =
  OperationOf<M, P> extends { responses: infer Responses }
    ? 204 extends keyof Responses
      ? null
      : ContentOf<Responses[keyof Responses]>
    : never;

type Needed<K extends string, V> = undefined extends V ? { [key in K]?: V } : { [key in K]: V };

export type RequestOptions<M extends Method, P extends PathOf<M>> = Needed<
  'path',
  PathValues<M, P>
> &
  Needed<'body', BodyOf<M, P>> & {
    query?: { readonly [K in QueryKeyOf<M, P>]?: string };
    headers?: Readonly<Record<string, string>>;
    signal?: AbortSignal;
    cache?: RequestCache;
  };

export type OptionsArgument<M extends Method, P extends PathOf<M>> =
  Record<never, never> extends RequestOptions<M, P>
    ? [options?: RequestOptions<M, P>]
    : [options: RequestOptions<M, P>];

type FilledPath<
  Path extends string,
  Values,
> = Path extends `${infer Head}{${infer Name}}${infer Tail}`
  ? `${Head}${Name extends keyof Values ? (Values[Name] extends number ? number : string) : never}${FilledPath<Tail, Values>}`
  : Path;

export type UrlOf<M extends Method> = {
  [P in PathOf<M>]: FilledPath<P, PathValues<M, P>>;
}[PathOf<M>];

export type AnyResult = {
  [M in Method]: { [P in PathOf<M>]: ResultOf<M, P> }[PathOf<M>];
}[Method];
