import { Component, signal } from '@angular/core';
import { CurrencyPipe, NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { bootstrapApplication } from '@angular/platform-browser';

interface Account { username: string; role: 'ROLE_OWNER' | 'ROLE_STAFF'; }
interface Product { id: number; name: string; category: string; stock: number; low_stock_threshold: number; unit_cost: number; }
interface Batch { id: number; code: string; product: string; expiry: string; quantity: number; unit_cost: number; }
interface Dashboard { totalProducts: number; lowStock: number; expiring: Batch[]; sellFirst: Partial<Batch>; atRisk: number; }
interface Movement { id: number; code: string; kind: string; quantity: number; canceled: boolean; created_at: string; created_by: string; }
interface Waste { at_risk: number; expired_on_hand: number; recorded_loss: number; }
const pages = ['Overview', 'Products', 'Batches', 'Expiry alerts', 'Movements', 'Waste analytics'] as const;
type Page = typeof pages[number];

@Component({
  selector: 'stockpulse-root',
  imports: [FormsModule, CurrencyPipe, NgTemplateOutlet],
  templateUrl: './app.html'
})
class App {
  readonly account = signal<Account | null>(null);
  readonly page = signal<Page>('Overview');
  readonly message = signal('');
  readonly failed = signal(false);
  readonly busy = signal(false);
  readonly dashboard = signal<Dashboard | null>(null);
  readonly products = signal<Product[]>([]);
  readonly batches = signal<Batch[]>([]);
  readonly movements = signal<Movement[]>([]);
  readonly waste = signal<Waste | null>(null);
  readonly today = new Date().toISOString().slice(0, 10);
  readonly units = [
    ['SALE', 'Sale'], ['RESTOCK', 'Restock'], ['RETURN', 'Customer return'],
    ['DAMAGE', 'Damage'], ['EXPIRY_WRITE_OFF', 'Expiry write-off']
  ];
  username = 'owner';
  password = '';
  search = '';
  expiryWindow = 7;
  item = { id: 0, name: '', category: '', lowStockThreshold: 0, unitCost: 0 };
  delivery = { productId: 0, code: '', expiry: '', quantity: 1 };
  movement = { batchId: 0, kind: 'SALE', quantity: 1 };
  private authorization = '';

  visiblePages() {
    return this.account()?.role === 'ROLE_OWNER' ? pages : pages.filter(page => page !== 'Waste analytics');
  }

  async signIn() {
    await this.run(async () => {
      const bytes = new TextEncoder().encode(this.username + ':' + this.password);
      this.authorization = 'Basic ' + btoa(Array.from(bytes, byte => String.fromCharCode(byte)).join(''));
      this.password = '';
      const account = await this.api<Account>('/me');
      this.dashboard.set(await this.api<Dashboard>('/dashboard'));
      this.page.set('Overview');
      this.account.set(account);
    });
    if (!this.account()) this.authorization = '';
  }

  signOut() {
    this.authorization = '';
    this.account.set(null);
    this.message.set('');
    this.search = '';
    this.clearProduct();
    this.delivery = { productId: 0, code: '', expiry: '', quantity: 1 };
    this.movement = { batchId: 0, kind: 'SALE', quantity: 1 };
  }

  async navigate(page: Page) {
    await this.run(async () => {
      await this.load(page);
      this.page.set(page);
    });
  }

  async sell(batchId: number) {
    this.movement = { batchId, kind: 'SALE', quantity: 1 };
    await this.navigate('Movements');
  }

  edit(product: Product) {
    this.item = { id: product.id, name: product.name, category: product.category,
      lowStockThreshold: product.low_stock_threshold, unitCost: product.unit_cost };
  }

  clearProduct() {
    this.item = { id: 0, name: '', category: '', lowStockThreshold: 0, unitCost: 0 };
  }

  async saveProduct() {
    const { id, ...item } = this.item;
    await this.mutate(id ? '/products/' + id : '/products', item, 'Product saved.', () => this.clearProduct(), id ? 'PUT' : 'POST');
  }

  async receive() {
    await this.mutate('/batches', this.delivery, 'Delivery received.', () => {
      this.delivery = { productId: 0, code: '', expiry: '', quantity: 1 };
    });
  }

  async record() {
    await this.mutate('/movements', this.movement, 'Movement recorded.', () => {
      this.movement.quantity = 1;
    });
  }

  async cancel(id: number) {
    await this.mutate('/movements/' + id + '/cancel', {}, 'Sale canceled. Stock restored.');
  }

  private async mutate(path: string, data: object, message: string, saved?: () => void, method = 'POST') {
    await this.run(async () => {
      await this.api(path, method, data);
      saved?.();
      this.message.set(message);
      try {
        await this.load(this.page());
      } catch {
        this.failed.set(true);
        this.message.set(message + ' The view could not refresh. Reload this page before making another change.');
      }
    });
  }

  private async load(page: Page) {
    switch (page) {
      case 'Overview': this.dashboard.set(await this.api<Dashboard>('/dashboard')); break;
      case 'Products': this.products.set(await this.api<Product[]>('/products?search=' + encodeURIComponent(this.search))); break;
      case 'Batches': {
        const [products, batches] = await Promise.all([this.api<Product[]>('/products'), this.api<Batch[]>('/batches')]);
        this.products.set(products);
        this.batches.set(batches);
        break;
      }
      case 'Expiry alerts': this.batches.set(await this.api<Batch[]>('/expiry?days=' + this.expiryWindow)); break;
      case 'Movements': {
        const [batches, moves] = await Promise.all([this.api<Batch[]>('/batches'), this.api<Movement[]>('/movements')]);
        this.batches.set(batches);
        this.movements.set(moves);
        break;
      }
      case 'Waste analytics': {
        const [report, batches] = await Promise.all([this.api<Waste>('/waste'), this.api<Batch[]>('/batches')]);
        this.waste.set(report);
        this.batches.set(batches.filter(batch => batch.expiry < this.today && batch.quantity > 0));
        break;
      }
    }
  }

  private async run(action: () => Promise<void>) {
    if (this.busy()) return;
    this.busy.set(true);
    this.failed.set(false);
    this.message.set('');
    try {
      await action();
    } catch (error) {
      this.failed.set(true);
      this.message.set(error instanceof Error ? error.message : 'Request failed.');
    } finally {
      this.busy.set(false);
    }
  }

  private async api<T>(path: string, method = 'GET', data?: object): Promise<T> {
    const response = await fetch('/api' + path, {
      method,
      headers: {
        Authorization: this.authorization,
        'X-StockPulse-Client': 'StockPulse',
        ...(data ? { 'Content-Type': 'application/json' } : {})
      },
      body: data ? JSON.stringify(data) : undefined
    });
    if (!response.ok) {
      if (response.status === 401) throw new Error('Check your username and password.');
      if (response.status === 403) throw new Error('Your account cannot perform this action.');
      const problem = await response.json().catch(() => null);
      throw new Error(problem?.detail ?? 'Request failed (' + response.status + ').');
    }
    return response.status === 204 ? undefined as T : response.json();
  }
}

bootstrapApplication(App);
