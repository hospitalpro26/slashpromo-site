import { WorkerEntrypoint } from 'cloudflare:workers';

// Only the named service binding on the authenticated Slashview API can read files.
export class PrivateBookFiles extends WorkerEntrypoint {
  fetch(request) {
    const url = new URL(request.url);
    if (request.method !== 'GET' || url.origin !== 'https://books.internal' ||
        !/^\/(cmdt-65-study|oxford-11-study|oxford-11-print|davidson-24-study)\/(0|[1-9]\d?)\.bin$/.test(url.pathname)) {
      return new Response(null, {status: 404});
    }
    return this.env.FILES.fetch(new Request('https://assets.internal' + url.pathname));
  }
}

export default { fetch() { return new Response(null, {status: 404}); } };
