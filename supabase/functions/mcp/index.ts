import { serveMcpRequest } from "./_gateway.ts";

Deno.serve((request) => serveMcpRequest(request));
