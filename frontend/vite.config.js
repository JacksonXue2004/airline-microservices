import {defineConfig} from 'vite'
const gateway='http://127.0.0.1:15080'
export default defineConfig({server:{host:'127.0.0.1',port:5178,strictPort:true,proxy:{'/api':gateway,'/auth':gateway}}})
