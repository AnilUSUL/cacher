import DefinitionWorkspace from './components/DefinitionWorkspace.jsx';

const config = {
  endpoint: '/clients', id: 'client', title: 'Client', caption: 'Client tanımları', singular: 'Client tanımı',
  fields: [{ key: 'code', label: 'Code', maxLength: 64 }, { key: 'name', label: 'Name', maxLength: 200 }],
};
export default function ClientWorkspace(props) {
  return <DefinitionWorkspace {...props} config={config} />;
}
