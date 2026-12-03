// Entry point for the bundled runtime. Everything is exposed on
// globalThis.__runtime and handed to plugins through require() in bootstrap.js.
import * as cheerio from 'cheerio';
import * as htmlparser2 from 'htmlparser2';
import * as domhandler from 'domhandler';
import dayjs from 'dayjs';
import { gcm } from '@noble/ciphers/aes.js';

globalThis.__runtime = {
  cheerio,
  htmlparser2,
  domhandler,
  dayjs,
  aes: { gcm },
};
