import { Component, computed, signal } from '@angular/core';
import { CurrencyPipe, DatePipe, NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { bootstrapApplication } from '@angular/platform-browser';

interface Profile { fullName: string; phone: string; designation: string; }
interface StaffProfile { username: string; profile: Profile; }
const emptyProfile = (): Profile => ({ fullName: '', phone: '', designation: '' });

interface Account {
  username: string;
  role: 'ROLE_OWNER' | 'ROLE_STAFF';
  canChangePassword: boolean;
  passwordChangeRequired: boolean;
}
class ApiError extends Error {
  constructor(readonly status: number, message: string) { super(message); }
}
interface Product { id: number; name: string; category: string; stock: number; low_stock_threshold: number; unit_cost: number; }
interface Batch { id: number; code: string; product: string; expiry: string; quantity: number; unit_cost: number; }
interface Dashboard { totalProducts: number; lowStock: number; expiring: Batch[]; sellFirst: Partial<Batch>; atRisk: number; }
interface Movement { id: number; code: string; kind: string; quantity: number; canceled: boolean; created_at: string; created_by: string; }
interface Waste { at_risk: number; expired_on_hand: number; recorded_loss: number; }
const pages = ['Overview', 'Products', 'Batches', 'Expiry alerts', 'Movements', 'Waste analytics', 'Staff profiles'] as const;
type Page = typeof pages[number] | 'Profile';

@Component({
  selector: 'stockpulse-root',
  imports: [FormsModule, CurrencyPipe, DatePipe, NgTemplateOutlet],
  templateUrl: './app.html'
})
class App {
  readonly account = signal<Account | null>(null);
  readonly page = signal<Page>('Overview');
  readonly profile = signal<Profile>(emptyProfile());
  readonly staffProfiles = signal<StaffProfile[]>([]);
  profileDraft = emptyProfile();
  readonly editingProfile = signal(false);
  readonly message = signal('');
  readonly failed = signal(false);
  readonly busy = signal(false);
  readonly dashboard = signal<Dashboard | null>(null);
  readonly products = signal<Product[]>([]);
  readonly batches = signal<Batch[]>([]);
  readonly movements = signal<Movement[]>([]);
  readonly waste = signal<Waste | null>(null);
  get today() {
    return new Date().toISOString().slice(0, 10);
  }

  readonly expiryChart = computed(() => {
    const start = Date.parse(this.today);
    const days = Array.from({ length: 8 }, (_, offset) => ({
      date: new Date(start + offset * 86_400_000).toISOString().slice(0, 10),
      units: 0
    }));
    for (const batch of this.dashboard()?.expiring ?? []) {
      const offset = (Date.parse(batch.expiry) - start) / 86_400_000;
      const day = days[offset];
      if (day) day.units += batch.quantity;
    }
    const max = Math.max(1, ...days.map(day => day.units));
    return days.map(day => ({ ...day, percent: 100 * day.units / max }));
  });

  readonly stockChart = computed(() => {
    const total = this.dashboard()?.totalProducts ?? 0;
    const low = this.dashboard()?.lowStock ?? 0;
    return [
      { label: 'Low stock', count: low, percent: total ? 100 * low / total : 0, low: true },
      { label: 'Above threshold', count: total - low, percent: total ? 100 * (total - low) / total : 0, low: false }
    ];
  });
  readonly units = [
    ['SALE', 'Sale'], ['RESTOCK', 'Restock'], ['RETURN', 'Customer return'],
    ['DAMAGE', 'Damage'], ['EXPIRY_WRITE_OFF', 'Expiry write-off']
  ];
  readonly authMode = signal<'signin' | 'signup'>('signin');
  readonly usernamePattern = /^[A-Za-z0-9][A-Za-z0-9._-]{2,39}$/;
  readonly requiredPhonePattern = /^[0-9+(). -]*[0-9][0-9+(). -]*$/;
  signupDetails = emptyProfile();
  staffDraft = { ...emptyProfile(), username: '', password: '' };
  readonly addingStaff = signal(false);
  readonly showPassword = signal(false);
  username = '';
  signupCode = '';
  password = '';
  search = '';
  expiryWindow = 7;
  item = { id: 0, name: '', category: '', lowStockThreshold: 0, unitCost: 0 };
  delivery = { productId: 0, code: '', expiry: '', quantity: 1 };
  movement = { batchId: 0, kind: 'SALE', quantity: 1 };
  readonly restoringSession = signal(true);
  readonly editingPassword = signal(false);
  passwordDraft = { currentPassword: '', newPassword: '', confirmPassword: '' };

  constructor() {
    void this.restoreSession();
  }

  private async restoreSession() {
    try {
      await this.loadSession();
    } catch (error) {
      if (!(error instanceof ApiError && error.status === 401)) {
        this.failed.set(true);
        this.message.set('The workspace could not load. Try signing in again.');
      }
    } finally {
      this.restoringSession.set(false);
    }
  }

  private async loadSession() {
    const account = await this.api<Account>('/me');
    if (!account.passwordChangeRequired) {
      const [dashboard, profile] = await Promise.all([
        this.api<Dashboard>('/dashboard'), this.api<Profile>('/accounts/profile')
      ]);
      this.dashboard.set(dashboard);
      this.profile.set(profile);
    }
    this.page.set('Overview');
    this.account.set(account);
  }

  visiblePages() {
    return this.account()?.role === 'ROLE_OWNER' ? pages : pages.filter(page => page !== 'Waste analytics' && page !== 'Staff profiles');
  }

  switchAuth(mode: 'signin' | 'signup') {
    this.authMode.set(mode);
    this.message.set('');
    this.password = '';
    this.signupCode = '';
    this.signupDetails = emptyProfile();
    this.showPassword.set(false);
  }

  async submitAuth() {
    if (this.authMode() === 'signin') {
      await this.signIn();
      return;
    }
    await this.run(async () => {
      await this.api('/accounts/OWNER', 'POST', {
        account: { ...this.signupDetails, username: this.username.trim(), password: this.password },
        code: this.signupCode.trim()
      });
      this.switchAuth('signin');
      this.message.set('Account created. Sign in with your new password.');
    });
  }

  async signIn() {
    await this.run(async () => {
      const bytes = new TextEncoder().encode(this.username.trim() + ':' + this.password);
      const credentials = 'Basic ' + btoa(Array.from(bytes, byte => String.fromCharCode(byte)).join(''));
      await this.api('/session', 'POST', undefined, credentials);
      this.password = '';
      this.showPassword.set(false);
      await this.loadSession();
    });
  }

  closeAccountMenuOnBlur(event: FocusEvent, menu: HTMLDetailsElement) {
    const next = event.relatedTarget;
    if (!(next instanceof Node) || !menu.contains(next)) {
      menu.open = false;
    }
  }

  async signOut() {
    await this.run(async () => {
      await this.api('/session/logout', 'POST');
      this.clearSession();
    });
  }

  private clearSession() {
    this.cancelPasswordEdit();
    this.switchAuth('signin');
    this.username = '';
    this.account.set(null);
    this.message.set('');
    this.search = '';
    this.dashboard.set(null);
    this.profile.set(emptyProfile());
    this.profileDraft = emptyProfile();
    this.editingProfile.set(false);
    this.staffProfiles.set([]);
    this.closeStaffForm();
    this.products.set([]);
    this.batches.set([]);
    this.movements.set([]);
    this.waste.set(null);
    this.clearProduct();
    this.delivery = { productId: 0, code: '', expiry: '', quantity: 1 };
    this.movement = { batchId: 0, kind: 'SALE', quantity: 1 };
  }

  beginPasswordEdit() {
    this.cancelPasswordEdit();
    this.message.set('');
    this.failed.set(false);
    this.editingPassword.set(true);
  }

  cancelPasswordEdit() {
    this.passwordDraft = { currentPassword: '', newPassword: '', confirmPassword: '' };
    this.editingPassword.set(false);
  }

  async changePassword() {
    const { currentPassword, newPassword, confirmPassword } = this.passwordDraft;
    if (newPassword !== confirmPassword) return;
    const username = this.account()?.username ?? '';
    await this.run(async () => {
      await this.api('/accounts/password', 'PUT', { currentPassword, newPassword });
      this.clearSession();
      this.username = username;
      this.message.set('Password changed. Sign in with your new password.');
    });
  }

  async navigate(page: Page) {
    this.cancelPasswordEdit();
    await this.run(async () => {
      await this.load(page);
      if (page !== 'Staff profiles') this.closeStaffForm();
      this.page.set(page);
    });
  }

  openStaffForm() {
    this.message.set('');
    this.failed.set(false);
    this.addingStaff.set(true);
  }

  closeStaffForm() {
    this.staffDraft = { ...emptyProfile(), username: '', password: '' };
    this.addingStaff.set(false);
  }

  async createStaff() {
    await this.mutate('/accounts/staff', this.staffDraft, 'Staff account created.', () => this.closeStaffForm());
  }

  editProfile() {
    this.profileDraft = { ...this.profile() };
    this.message.set('');
    this.failed.set(false);
    this.editingProfile.set(true);
  }

  cancelProfileEdit() {
    this.editingProfile.set(false);
    this.message.set('');
    this.failed.set(false);
  }

  async saveProfile() {
    const profile: Profile = {
      fullName: this.profileDraft.fullName.trim(),
      phone: this.profileDraft.phone.trim(),
      designation: this.profileDraft.designation.trim()
    };
    await this.run(async () => {
      await this.api('/accounts/profile', 'PUT', profile);
      this.profile.set(profile);
      this.editingProfile.set(false);
      this.message.set('Profile saved.');
    });
  }

  async selectExpiryWindow(days: number) {
    await this.run(async () => {
      this.batches.set(await this.api<Batch[]>('/expiry?days=' + days));
      this.expiryWindow = days;
    });
  }

  movementLabel(kind: string) {
    return this.units.find(([key]) => key === kind)?.[1] ?? 'Sale reversal';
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
      case 'Profile': {
        const profile = await this.api<Profile>('/accounts/profile');
        this.profile.set(profile);
        this.editingProfile.set(false);
        break;
      }
      case 'Staff profiles': {
        this.staffProfiles.set(await this.api<StaffProfile[]>('/accounts/staff'));
        break;
      }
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

  private async api<T>(path: string, method = 'GET', data?: object, authorization?: string): Promise<T> {
    const response = await fetch('/api' + path, {
      method,
      headers: {
        ...(authorization ? { Authorization: authorization } : {}),
        'X-StockPulse-Client': 'StockPulse',
        ...(data ? { 'Content-Type': 'application/json' } : {})
      },
      body: data ? JSON.stringify(data) : undefined
    });
    if (!response.ok) {
      if (response.status === 401) {
        if (this.account()) {
          this.clearSession();
          throw new ApiError(401, 'Your session ended. Sign in again.');
        }
        throw new ApiError(401, 'Check your username and password.');
      }
      const problem = await response.json().catch(() => null);
      if (response.status === 403 && !problem?.detail) {
        throw new Error('Your account cannot perform this action.');
      }
      throw new Error(problem?.detail ?? 'Request failed (' + response.status + ').');
    }
    const body = await response.text();
    return body ? JSON.parse(body) as T : undefined as T;
  }
}

bootstrapApplication(App);
