import DefinitionWorkspace from './components/DefinitionWorkspace.jsx';

const config = {
  endpoint: '/external-services', id: 'external-service', title: 'Dış Servis', caption: 'Dış servis tanımları', singular: 'Dış servis tanımı',
  fields: [{ key: 'code', label: 'Code', maxLength: 64 }, { key: 'name', label: 'Name', maxLength: 200 },
    { key: 'url', label: 'URL', maxLength: 2048, type: 'url' }],
};
export default function ExternalServiceWorkspace(props) {
  return <DefinitionWorkspace {...props} config={config} />;
}
